package com.example.backend.service.impl;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.backend.common.PageVO;
import com.example.backend.dto.AdminLogPageQueryDTO;
import com.example.backend.exception.BusinessException;
import com.example.backend.mapper.AdminLogMapper;
import com.example.backend.service.AdminLogService;
import com.example.backend.service.UserService;
import com.example.backend.vo.AdminLogSummaryVO;
import com.example.backend.vo.AdminLogVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.List;

/** 管理员操作审计日志业务实现。 */
@Service
@RequiredArgsConstructor
public class AdminLogServiceImpl implements AdminLogService {

    private static final int MIN_KEEP_DAYS = 7;
    private static final int MAX_KEEP_DAYS = 3650;

    private final AdminLogMapper adminLogMapper;
    private final UserService userService;

    @Override
    public PageVO<AdminLogVO> pageLogs(AdminLogPageQueryDTO query) {
        String targetType = clean(query.getTargetType());
        String action = clean(query.getAction());
        String keyword = clean(query.getKeyword());
        LocalDate start = parseDate(query.getStartDate(), "开始日期");
        LocalDate end = parseDate(query.getEndDate(), "结束日期");
        if (start != null && end != null && start.isAfter(end)) {
            throw new BusinessException(400, "开始日期不能晚于结束日期");
        }
        LocalDateTime startTime = start == null ? null : start.atStartOfDay();
        // 结束日期采用次日零点左闭右开，避免漏查当天 23:59:59 内的记录。
        LocalDateTime endTime = end == null ? null : end.plusDays(1).atStartOfDay();

        Page<AdminLogVO> page = new Page<>(query.getPageNum(), query.getPageSize());
        Page<AdminLogVO> result = adminLogMapper.selectAdminLogPage(
                page, targetType, action, keyword, startTime, endTime);
        return PageVO.of(result, result.getRecords());
    }

    @Override
    public AdminLogSummaryVO getSummary() {
        LocalDateTime todayStart = LocalDate.now().atStartOfDay();
        LocalDateTime sevenDaysAgo = LocalDateTime.now().minusDays(7);
        long total = adminLogMapper.countTotalLogs();
        long today = adminLogMapper.countLogsSince(todayStart);
        long activeOps = adminLogMapper.countActiveOperatorsSince(sevenDaysAgo);
        List<AdminLogSummaryVO.ModuleCount> modules = adminLogMapper.selectModuleCounts();
        List<String> actions = adminLogMapper.selectDistinctActions();
        return new AdminLogSummaryVO(
                total,
                today,
                activeOps,
                modules == null ? List.of() : modules,
                actions == null ? List.of() : actions
        );
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int cleanupExpiredLogs(int keepDays) {
        if (keepDays < MIN_KEEP_DAYS || keepDays > MAX_KEEP_DAYS) {
            throw new BusinessException(400, "日志保留天数须在 7 ~ 3650 天之间");
        }
        Long operatorId = userService.getCurrentUser().getId();
        LocalDateTime cutoff = LocalDateTime.now().minusDays(keepDays);
        int deleted = adminLogMapper.deleteLogsBefore(cutoff);
        // 清理操作本身写入审计表，保证历史删除可追溯、不留审计盲区。
        String reason = "清理 " + keepDays + " 天前历史日志，共移除 " + deleted + " 条";
        adminLogMapper.insertSystemLog(operatorId, "CLEANUP_LOGS", reason);
        return deleted;
    }

    private String clean(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private LocalDate parseDate(String raw, String label) {
        String text = clean(raw);
        if (text == null) return null;
        try {
            return LocalDate.parse(text);
        } catch (DateTimeParseException ex) {
            throw new BusinessException(400, label + "格式无效，请使用 yyyy-MM-dd");
        }
    }

}
