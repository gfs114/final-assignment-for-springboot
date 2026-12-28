package com.example.backend.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.example.backend.common.PageVO;
import com.example.backend.entity.Device;
import com.example.backend.entity.User;
import com.example.backend.entity.UserFavorite;
import com.example.backend.exception.ResourceNotFoundException;
import com.example.backend.mapper.DeviceMapper;
import com.example.backend.mapper.UserFavoriteMapper;
import com.example.backend.service.DeviceService;
import com.example.backend.service.FavoriteService;
import com.example.backend.service.UserService;
import com.example.backend.vo.DeviceBriefVO;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 用户收藏业务实现：
 * 所有收藏/取消写路径严格按「设备行锁 -> 持久化版本行锁 -> 收藏当前读」统一加锁顺序在同事务内串行执行，
 * 版本号持久化在 MySQL user_favorite_versions 表（随事务一起提交或回滚），不受 Redis 故障/恢复影响。
 */
@Service
@RequiredArgsConstructor
public class FavoriteServiceImpl extends ServiceImpl<UserFavoriteMapper, UserFavorite> implements FavoriteService {

    private final UserService userService;
    private final DeviceMapper deviceMapper;
    private final DeviceService deviceService;

    @Override
    public PageVO<DeviceBriefVO> pageFavorites(int pageNum, int pageSize) {
        User current = userService.getCurrentUser();
        int safePage = Math.max(1, pageNum);
        int safeSize = Math.max(1, Math.min(100, pageSize));
        Page<UserFavorite> page = page(
                new Page<>(safePage, safeSize),
                new LambdaQueryWrapper<UserFavorite>()
                        .eq(UserFavorite::getUserId, current.getId())
                        .orderByDesc(UserFavorite::getCreatedAt)
                        .orderByDesc(UserFavorite::getId)
        );
        List<Long> deviceIds = page.getRecords().stream().map(UserFavorite::getDeviceId).toList();
        if (deviceIds.isEmpty()) {
            return PageVO.of(page, List.of());
        }
        List<Device> devices = deviceMapper.selectByIds(deviceIds);
        Map<Long, Device> deviceMap = new LinkedHashMap<>();
        for (Device device : devices) {
            deviceMap.put(device.getId(), device);
        }
        // 批量查询设备不保证返回顺序，按收藏记录的顺序还原列表。
        List<DeviceBriefVO> records = new ArrayList<>();
        for (Long deviceId : deviceIds) {
            Device device = deviceMap.get(deviceId);
            if (device != null) {
                DeviceBriefVO vo = deviceService.toBriefVO(device);
                vo.setFavorited(true);
                records.add(vo);
            }
        }
        return PageVO.of(page, records);
    }

    /**
     * 返回当前用户全部已收藏的设备 ID，供前端刷新后一次性回填各列表卡片的收藏星标状态。
     */
    @Override
    public List<Long> listFavoriteDeviceIds() {
        User current = userService.getCurrentUser();
        return list(new LambdaQueryWrapper<UserFavorite>()
                .select(UserFavorite::getDeviceId)
                .eq(UserFavorite::getUserId, current.getId())
                .orderByDesc(UserFavorite::getCreatedAt)
                .orderByDesc(UserFavorite::getId))
                .stream()
                .map(UserFavorite::getDeviceId)
                .toList();
    }

    @Override
    public boolean isFavorited(Long deviceId) {
        return getFavoriteState(deviceId).favorited();
    }

    @Override
    public FavoriteStateResult getFavoriteState(Long deviceId) {
        User current = userService.getCurrentUser();
        UserFavorite existing = findExistingSnapshot(current.getId(), deviceId);
        Long rawVer = baseMapper.selectVersion(current.getId(), deviceId);
        long ver = rawVer != null ? rawVer : 0L;
        return new FavoriteStateResult(existing != null, existing != null ? existing.getId() : null, ver, false, false);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void addFavorite(Long deviceId) {
        addFavorite(deviceId, false, null);
    }

    /**
     * 收藏设备：统一按「锁定有效设备 -> 锁定持久化版本行 -> 当前读收藏行」顺序串行化，
     * 保证 REPEATABLE READ 隔离级别下始终读取最新已提交状态，并与业务版本号同事务提交或回滚。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public FavoriteStateResult addFavorite(Long deviceId, boolean onlyIfAbsent, Long expectedVersion) {
        User current = userService.getCurrentUser();
        Device device = deviceMapper.lockActiveById(deviceId);
        if (device == null) {
            throw new ResourceNotFoundException("设备", "id", deviceId);
        }
        long currentVer = lockAndReadVersion(current.getId(), deviceId);
        UserFavorite existing = baseMapper.lockExistingForUpdate(current.getId(), deviceId);
        if (expectedVersion != null && !expectedVersion.equals(currentVer)) {
            return new FavoriteStateResult(existing != null, existing != null ? existing.getId() : null, currentVer, false, true);
        }
        if (existing != null) {
            return new FavoriteStateResult(true, existing.getId(), currentVer, false, onlyIfAbsent);
        }
        UserFavorite favorite = new UserFavorite();
        favorite.setUserId(current.getId());
        favorite.setDeviceId(deviceId);
        try {
            save(favorite);
        } catch (DuplicateKeyException ignored) {
            UserFavorite concurrent = baseMapper.lockExistingForUpdate(current.getId(), deviceId);
            long latestVer = lockAndReadVersion(current.getId(), deviceId);
            return new FavoriteStateResult(true, concurrent != null ? concurrent.getId() : null, latestVer, false, onlyIfAbsent);
        }
        baseMapper.incrementVersion(current.getId(), deviceId);
        long newVer = currentVer + 1L;
        // 仅在数据库事务提交成功后增加收藏热度，回滚或重复收藏不计分。
        deviceService.syncFavoriteHeatAfterCommit(deviceId, device.getCategory(), current.getId(), newVer, true);
        return new FavoriteStateResult(true, favorite.getId(), newVer, true, false);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void removeFavorite(Long deviceId) {
        removeFavorite(deviceId, null, null);
    }

    /**
     * 取消收藏（普通取消、AI 确认取消与 AI 条件撤销完全共用同一锁序与当前读）：
     * 统一先锁设备行，再锁持久化版本行与收藏记录当前读；条件不匹配时返回 conflict=true 且不改写数据与热度。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public FavoriteStateResult removeFavorite(Long deviceId, Long expectedFavoriteId, Long expectedVersion) {
        User current = userService.getCurrentUser();
        Device lockedDevice = deviceMapper.lockAnyById(deviceId);
        long currentVer = lockAndReadVersion(current.getId(), deviceId);
        if (lockedDevice == null) {
            boolean conflict = expectedFavoriteId != null || (expectedVersion != null && expectedVersion != currentVer);
            return new FavoriteStateResult(false, null, currentVer, false, conflict);
        }
        UserFavorite existing = baseMapper.lockExistingForUpdate(current.getId(), deviceId);

        if (expectedVersion != null && !expectedVersion.equals(currentVer)) {
            return new FavoriteStateResult(existing != null, existing != null ? existing.getId() : null, currentVer, false, true);
        }
        if (expectedFavoriteId != null && (existing == null || !expectedFavoriteId.equals(existing.getId()))) {
            return new FavoriteStateResult(existing != null, existing != null ? existing.getId() : null, currentVer, false, true);
        }
        if (existing == null) {
            return new FavoriteStateResult(false, null, currentVer, false, false);
        }

        boolean removed = remove(new LambdaQueryWrapper<UserFavorite>()
                .eq(UserFavorite::getId, existing.getId())
                .eq(UserFavorite::getUserId, current.getId())
                .eq(UserFavorite::getDeviceId, deviceId));
        if (!removed) {
            UserFavorite live = baseMapper.lockExistingForUpdate(current.getId(), deviceId);
            boolean conditional = expectedFavoriteId != null || expectedVersion != null;
            return new FavoriteStateResult(live != null, live != null ? live.getId() : null, currentVer, false, conditional);
        }
        baseMapper.incrementVersion(current.getId(), deviceId);
        long newVer = currentVer + 1L;

        // 仅实际删除一条收藏记录且设备仍存在时在提交后扣减热度，防止反复取消刷负分。
        if (lockedDevice.getDeleted() == null || lockedDevice.getDeleted() == 0) {
            deviceService.syncFavoriteHeatAfterCommit(deviceId, lockedDevice.getCategory(), current.getId(), newVer, false);
        }
        return new FavoriteStateResult(false, null, newVer, true, false);
    }

    private long lockAndReadVersion(Long userId, Long deviceId) {
        Long locked = baseMapper.lockVersionForUpdate(userId, deviceId);
        return locked != null ? locked : 0L;
    }

    private UserFavorite findExistingSnapshot(Long userId, Long deviceId) {
        return getOne(new LambdaQueryWrapper<UserFavorite>()
                .select(UserFavorite::getId)
                .eq(UserFavorite::getUserId, userId)
                .eq(UserFavorite::getDeviceId, deviceId)
                .last("LIMIT 1"));
    }

}
