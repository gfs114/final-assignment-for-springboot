package com.example.backend.service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.example.backend.common.PageVO;
import com.example.backend.dto.CorrectionPageQueryDTO;
import com.example.backend.dto.CorrectionReviewDTO;
import com.example.backend.dto.CorrectionSubmitDTO;
import com.example.backend.entity.DeviceCorrection;
import com.example.backend.vo.CorrectionVO;

import java.util.Map;

/** 设备参数纠错工单的字段查询、提交、撤回与管理员审核服务接口。 */
public interface DeviceCorrectionService extends IService<DeviceCorrection> {
    Map<String, String> fields(Long deviceId);

    Long submit(CorrectionSubmitDTO dto);

    PageVO<CorrectionVO> mine(CorrectionPageQueryDTO query);

    void withdraw(Long id);

    PageVO<CorrectionVO> queue(CorrectionPageQueryDTO query, boolean audit);

    void review(Long id, CorrectionReviewDTO dto);
}
