package com.example.backend.controller;

import com.example.backend.common.JsonResult;
import com.example.backend.common.PageVO;
import com.example.backend.dto.CorrectionPageQueryDTO;
import com.example.backend.dto.CorrectionReviewDTO;
import com.example.backend.service.DeviceCorrectionService;
import com.example.backend.vo.CorrectionVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 管理员审核队列与只读审核日志。 */
@RestController
@RequestMapping("/api/admin/corrections")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class AdminCorrectionController {

    private final DeviceCorrectionService service;

    @GetMapping
    public JsonResult<PageVO<CorrectionVO>> queue(@Valid CorrectionPageQueryDTO query) {
        return JsonResult.success("查询成功", service.queue(query, false));
    }

    @GetMapping("/logs")
    public JsonResult<PageVO<CorrectionVO>> logs(@Valid CorrectionPageQueryDTO query) {
        return JsonResult.success("查询成功", service.queue(query, true));
    }

    @PutMapping("/{id}/review")
    public JsonResult<Void> review(@PathVariable Long id, @Valid @RequestBody CorrectionReviewDTO dto) {
        service.review(id, dto);
        return JsonResult.success("审核完成");
    }
}
