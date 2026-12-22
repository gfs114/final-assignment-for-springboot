package com.example.backend.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.example.backend.common.PageVO;
import com.example.backend.dto.CorrectionPageQueryDTO;
import com.example.backend.dto.CorrectionReviewDTO;
import com.example.backend.dto.CorrectionSubmitDTO;
import com.example.backend.entity.Device;
import com.example.backend.entity.DeviceCorrection;
import com.example.backend.entity.DeviceSku;
import com.example.backend.exception.BusinessException;
import com.example.backend.exception.ResourceNotFoundException;
import com.example.backend.mapper.DeviceCorrectionMapper;
import com.example.backend.mapper.DeviceMapper;
import com.example.backend.mapper.DeviceSkuMapper;
import com.example.backend.service.DeviceCorrectionService;
import com.example.backend.service.DeviceService;
import com.example.backend.service.UserService;
import com.example.backend.vo.CorrectionVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** 纠错只允许从待审核流转到一个终态，审批时重新检查设备和可修改字段。 */
@Service
@RequiredArgsConstructor
public class DeviceCorrectionServiceImpl extends ServiceImpl<DeviceCorrectionMapper, DeviceCorrection>
        implements DeviceCorrectionService {

    private static final String PENDING = "PENDING";
    private static final String SPEC_PREFIX = "specs.";
    private static final Set<String> INDEPENDENT_SPECS = Set.of(
            "屏幕", "处理器", "电池容量", "显卡", "重量/电池", "续航/充电",
            "特色", "类型", "声学/单元", "续航/阻抗", "降噪/连接",
            "CPU", "GPU", "制程", "AI/基带", "接口/功耗", "架构/制程", "核心/线程",
            "缓存/核显", "显存", "核心规模", "形态/架构", "频率/功耗");

    private final DeviceMapper deviceMapper;
    private final DeviceSkuMapper skuMapper;
    private final DeviceService deviceService;
    private final UserService userService;

    @Override
    public Map<String, String> fields(Long deviceId) {
        Device device = deviceMapper.selectById(deviceId);
        if (device == null) throw new ResourceNotFoundException("设备不存在或已下架");
        return allowedFields(device, false);
    }

    // 弹窗与写入共用白名单。有 SKU 时内存与存储由配置维护，不能从工单单独修改。
    private Map<String, String> allowedFields(Device device, boolean locked) {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("summary", device.getSummary());
        if (device.getSpecs() == null) return values;
        device.getSpecs().forEach((key, value) -> {
            if (value == null || value.length() > 16383) return;
            boolean memory = "内存/存储".equals(key);
            if (memory) {
                // 审核可能已建立事务快照，锁定读才能看到并发编辑刚提交的配置。
                DeviceSku sku = skuMapper.selectOne(new LambdaQueryWrapper<DeviceSku>()
                        .select(DeviceSku::getId).eq(DeviceSku::getDeviceId, device.getId())
                        .last(locked ? "LIMIT 1 FOR SHARE" : "LIMIT 1"));
                if (sku != null) return;
            }
            if (memory || INDEPENDENT_SPECS.contains(key)) values.put(SPEC_PREFIX + key, value);
        });
        return values;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long submit(CorrectionSubmitDTO dto) {
        Long userId = userService.getCurrentUser().getId();
        Device device = deviceMapper.lockActiveById(dto.getDeviceId());
        if (device == null) throw new ResourceNotFoundException("设备不存在或已下架");
        String key = dto.getFieldKey();
        String original = allowedFields(device, true).get(key);
        if (original == null) throw new BusinessException("该字段不支持纠错");
        if (!original.equals(dto.getOldValue())) throw conflict();
        String value = dto.getNewValue().strip();
        if (original.strip().equals(value)) throw new BusinessException("建议值与原值相同");
        // 同一设备先锁后查，防止连续点击或并发请求重复创建待审工单。
        DeviceCorrection pending = getOne(new LambdaQueryWrapper<DeviceCorrection>()
                .eq(DeviceCorrection::getDeviceId, device.getId()).eq(DeviceCorrection::getUserId, userId)
                .eq(DeviceCorrection::getFieldKey, key).eq(DeviceCorrection::getStatus, PENDING)
                .last("LIMIT 1 FOR UPDATE"));
        if (pending != null) throw new BusinessException(409, "该参数已有待审核工单，请在我的纠错中查看");

        DeviceCorrection ticket = new DeviceCorrection();
        ticket.setDeviceId(device.getId());
        ticket.setDeviceName(device.getName());
        ticket.setUserId(userId);
        ticket.setFieldKey(key);
        ticket.setOldValue(original);
        ticket.setNewValue(value);
        ticket.setEvidence(dto.getEvidence().strip());
        ticket.setStatus(PENDING);
        save(ticket);
        return ticket.getId();
    }

    @Override
    public PageVO<CorrectionVO> mine(CorrectionPageQueryDTO query) {
        return tickets(query, userService.getCurrentUser().getId(), false);
    }

    @Override
    public PageVO<CorrectionVO> queue(CorrectionPageQueryDTO query, boolean audit) {
        return tickets(query, null, audit);
    }

    private PageVO<CorrectionVO> tickets(CorrectionPageQueryDTO query, Long userId, boolean audit) {
        Page<CorrectionVO> page = baseMapper.selectTickets(new Page<>(query.getPageNum(), query.getPageSize()),
                userId, query.getStatus(), audit);
        return PageVO.of(page, page.getRecords());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void withdraw(Long id) {
        Long userId = userService.getCurrentUser().getId();
        boolean changed = update(new LambdaUpdateWrapper<DeviceCorrection>()
                .eq(DeviceCorrection::getId, id).eq(DeviceCorrection::getUserId, userId)
                .eq(DeviceCorrection::getStatus, PENDING).set(DeviceCorrection::getStatus, "WITHDRAWN"));
        if (!changed) throw new BusinessException(409, "工单不存在或已无法撤回");
    }

    /** 按设备、工单的顺序加锁，与提单保持一致。驳回不依赖设备仍在架。 */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void review(Long id, CorrectionReviewDTO dto) {
        Long operatorId = userService.getCurrentUser().getId();
        String reason = dto.getReason() == null ? "" : dto.getReason().strip();
        if (!dto.getApproved() && reason.isBlank()) throw new BusinessException("请填写驳回理由");

        DeviceCorrection initial = getById(id);
        if (initial == null) throw new ResourceNotFoundException("工单不存在");
        if (operatorId.equals(initial.getUserId())) throw new BusinessException("不能审核本人提交的工单");
        Device device = dto.getApproved() ? deviceMapper.lockActiveById(initial.getDeviceId()) : null;
        DeviceCorrection ticket = getOne(new LambdaQueryWrapper<DeviceCorrection>()
                .eq(DeviceCorrection::getId, id).last("FOR UPDATE"));
        if (ticket == null || !PENDING.equals(ticket.getStatus())) {
            throw new BusinessException(409, "工单已处理或已撤回");
        }

        if (dto.getApproved()) applyCorrection(ticket, device);
        String status = dto.getApproved() ? "APPROVED" : "REJECTED";
        if (!update(new LambdaUpdateWrapper<DeviceCorrection>().eq(DeviceCorrection::getId, id)
                .eq(DeviceCorrection::getStatus, PENDING).set(DeviceCorrection::getStatus, status))) {
            throw new BusinessException(409, "工单状态已变更");
        }
        if (baseMapper.insertReviewLog(operatorId, id, status, reason) != 1) {
            throw new BusinessException(500, "审核记录保存失败");
        }
        if (dto.getApproved()) deviceService.evictDeviceCachesAfterCommit();
    }

    // 只核对本字段，允许管理员并行修改设备的其他参数。
    private void applyCorrection(DeviceCorrection ticket, Device device) {
        if (device == null) throw new BusinessException(409, "设备已下架，请驳回工单");
        String key = ticket.getFieldKey();
        if (!ticket.getOldValue().equals(allowedFields(device, true).get(key))) throw conflict();
        int rows = "summary".equals(key)
                ? deviceMapper.correctSummary(device.getId(), ticket.getNewValue())
                : deviceMapper.correctSpec(device.getId(), key.substring(SPEC_PREFIX.length()), ticket.getNewValue());
        if (rows != 1) throw conflict();
    }

    private BusinessException conflict() {
        return new BusinessException(409, "原值或可修改字段已变化，请刷新并重新核对");
    }
}
