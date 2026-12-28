package com.example.backend;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.backend.common.PageVO;
import com.example.backend.dto.AdminLogPageQueryDTO;
import com.example.backend.entity.User;
import com.example.backend.exception.BusinessException;
import com.example.backend.mapper.AdminLogMapper;
import com.example.backend.service.UserService;
import com.example.backend.service.impl.AdminLogServiceImpl;
import com.example.backend.vo.AdminLogSummaryVO;
import com.example.backend.vo.AdminLogVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 日志管理服务单元测试：覆盖日期范围校验、分页检索、统计汇总与清理自审计。 */
@ExtendWith(MockitoExtension.class)
class AdminLogUnitTest {

    @Mock
    private AdminLogMapper adminLogMapper;

    @Mock
    private UserService userService;

    private AdminLogServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new AdminLogServiceImpl(adminLogMapper, userService);
    }

    @Test
    void pageLogsRejectsInvalidDateRangeAndQueriesInclusiveDayBounds() {
        AdminLogPageQueryDTO invalid = new AdminLogPageQueryDTO();
        invalid.setStartDate("2026-12-26");
        invalid.setEndDate("2026-12-20");
        assertThrows(BusinessException.class, () -> service.pageLogs(invalid));

        AdminLogPageQueryDTO valid = new AdminLogPageQueryDTO();
        valid.setPageNum(1);
        valid.setPageSize(20);
        valid.setTargetType("AI_CONFIG");
        valid.setKeyword("  ollama ");
        valid.setStartDate("2026-12-20");
        valid.setEndDate("2026-12-26");

        Page<AdminLogVO> mockedPage = new Page<>(1, 20);
        mockedPage.setTotal(1);
        mockedPage.setRecords(List.of(new AdminLogVO(
                1L, 1L, "admin", "系统管理员", "AI_CONFIG", 0L,
                "AI 引擎与运行配置", "SWITCH_PROVIDER", "openai -> ollama", LocalDateTime.now()
        )));
        when(adminLogMapper.selectAdminLogPage(any(), eq("AI_CONFIG"), eq(null), eq("ollama"), any(), any()))
                .thenReturn(mockedPage);

        PageVO<AdminLogVO> res = service.pageLogs(valid);
        assertEquals(1L, res.getTotal());
        assertEquals(1, res.getRecords().size());

        ArgumentCaptor<LocalDateTime> startCap = ArgumentCaptor.forClass(LocalDateTime.class);
        ArgumentCaptor<LocalDateTime> endCap = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(adminLogMapper).selectAdminLogPage(any(), eq("AI_CONFIG"), eq(null), eq("ollama"),
                startCap.capture(), endCap.capture());
        assertEquals(LocalDateTime.of(2026, 12, 20, 0, 0), startCap.getValue());
        assertEquals(LocalDateTime.of(2026, 12, 27, 0, 0), endCap.getValue());
    }

    @Test
    void getSummaryAggregatesCountsAndDistinctActions() {
        when(adminLogMapper.countTotalLogs()).thenReturn(24L);
        when(adminLogMapper.countLogsSince(any())).thenReturn(3L);
        when(adminLogMapper.countActiveOperatorsSince(any())).thenReturn(2L);
        when(adminLogMapper.selectModuleCounts()).thenReturn(List.of(
                new AdminLogSummaryVO.ModuleCount("AI_CONFIG", 14L),
                new AdminLogSummaryVO.ModuleCount("ARTICLE_SUBMISSION", 10L)
        ));
        when(adminLogMapper.selectDistinctActions()).thenReturn(List.of("APPROVE", "SWITCH_PROVIDER"));

        AdminLogSummaryVO summary = service.getSummary();
        assertEquals(24L, summary.getTotalCount());
        assertEquals(3L, summary.getTodayCount());
        assertEquals(2L, summary.getActiveOperatorCount());
        assertEquals(2, summary.getModuleCounts().size());
        assertEquals(2, summary.getActions().size());
    }

    @Test
    void cleanupExpiredLogsEnforcesRangeAndWritesSelfAuditRecord() {
        assertThrows(BusinessException.class, () -> service.cleanupExpiredLogs(3));
        assertThrows(BusinessException.class, () -> service.cleanupExpiredLogs(5000));
        verify(adminLogMapper, never()).deleteLogsBefore(any());

        User admin = new User();
        admin.setId(1L);
        when(userService.getCurrentUser()).thenReturn(admin);
        when(adminLogMapper.deleteLogsBefore(any())).thenReturn(12);

        int deleted = service.cleanupExpiredLogs(90);
        assertEquals(12, deleted);
        verify(adminLogMapper).insertSystemLog(eq(1L), eq("CLEANUP_LOGS"),
                eq("清理 90 天前历史日志，共移除 12 条"));
    }

}
