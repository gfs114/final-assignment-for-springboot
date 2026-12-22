package com.example.backend.controller;

import com.example.backend.common.JsonResult;
import com.example.backend.common.PageVO;
import com.example.backend.dto.CorrectionPageQueryDTO;
import com.example.backend.dto.CorrectionSubmitDTO;
import com.example.backend.service.DeviceCorrectionService;
import com.example.backend.vo.CorrectionVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** 本人身份由登录凭据确定，提交参数不能指定工单归属或审核状态。 */
@RestController
@RequestMapping("/api/user/corrections")
@RequiredArgsConstructor
public class DeviceCorrectionController {

    private final DeviceCorrectionService service;

    @GetMapping("/fields/{deviceId}")
    public JsonResult<Map<String, String>> fields(@PathVariable Long deviceId) {
        return JsonResult.success("查询成功", service.fields(deviceId));
    }

    @PostMapping
    public JsonResult<Long> submit(@Valid @RequestBody CorrectionSubmitDTO dto) {
        return JsonResult.success("纠错已提交", service.submit(dto));
    }

    @GetMapping
    public JsonResult<PageVO<CorrectionVO>> mine(@Valid CorrectionPageQueryDTO query) {
        return JsonResult.success("查询成功", service.mine(query));
    }

    @PutMapping("/{id}/withdraw")
    public JsonResult<Void> withdraw(@PathVariable Long id) {
        service.withdraw(id);
        return JsonResult.success("已撤回");
    }
}
