package com.example.backend.controller;

import com.example.backend.common.JsonResult;
import com.example.backend.service.ChipGraphService;
import com.example.backend.vo.ChipGraphVO;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 芯片图谱公开查询接口，按芯片品类返回厂商泳道谱系、搭载整机关联及同代竞品推荐。
 */
@RestController
@RequestMapping("/api/chips")
@RequiredArgsConstructor
public class ChipController {

    private final ChipGraphService chipGraphService;

    @GetMapping("/graph")
    public JsonResult<ChipGraphVO> getChipGraph(@RequestParam(defaultValue = "mobile-socs") String category) {
        return JsonResult.success("查询成功", chipGraphService.getChipGraph(category));
    }

}
