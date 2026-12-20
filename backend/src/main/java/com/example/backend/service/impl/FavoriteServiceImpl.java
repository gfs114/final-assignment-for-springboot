package com.example.backend.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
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
 * 用户收藏业务实现，负责当前登录用户的设备收藏分页、收藏 ID 列表查询与幂等收藏/取消操作。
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
        User current = userService.getCurrentUser();
        return count(new LambdaQueryWrapper<UserFavorite>()
                .eq(UserFavorite::getUserId, current.getId())
                .eq(UserFavorite::getDeviceId, deviceId)) > 0;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void addFavorite(Long deviceId) {
        User current = userService.getCurrentUser();
        Device device = deviceMapper.lockActiveById(deviceId);
        if (device == null) {
            throw new ResourceNotFoundException("设备", "id", deviceId);
        }
        if (isFavorited(deviceId)) {
            return;
        }
        UserFavorite favorite = new UserFavorite();
        favorite.setUserId(current.getId());
        favorite.setDeviceId(deviceId);
        try {
            save(favorite);
        } catch (DuplicateKeyException ignored) {
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void removeFavorite(Long deviceId) {
        User current = userService.getCurrentUser();
        remove(new LambdaQueryWrapper<UserFavorite>()
                .eq(UserFavorite::getUserId, current.getId())
                .eq(UserFavorite::getDeviceId, deviceId));
    }

}
