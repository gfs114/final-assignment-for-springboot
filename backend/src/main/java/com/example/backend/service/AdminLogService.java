package com.example.backend.service;

import com.example.backend.common.PageVO;
import com.example.backend.dto.AdminLogPageQueryDTO;
import com.example.backend.vo.AdminLogSummaryVO;
import com.example.backend.vo.AdminLogVO;

/** 管理员操作审计日志服务接口：支持多维分页检索、模块概览统计与带自审计的历史日志清理。 */
public interface AdminLogService {

    PageVO<AdminLogVO> pageLogs(AdminLogPageQueryDTO query);

    AdminLogSummaryVO getSummary();

    /** 清理指定保留天数之前的历史审计日志，并在同一事务内留存本次清理记录，返回实际清理条数。 */
    int cleanupExpiredLogs(int keepDays);

}
