package com.example.backend.controller;

import com.example.backend.common.JsonResult;
import com.example.backend.service.BrandService;
import com.example.backend.vo.BrandTreeVO;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 按品类筛选品牌树时隐藏没有匹配设备的分支，省略品类时保留完整层级。 */
@RestController
@RequestMapping("/api/brands")
@RequiredArgsConstructor
public class BrandController {

    private final BrandService brandService;

    @GetMapping("/tree")
    public JsonResult<List<BrandTreeVO>> getBrandTree(@RequestParam(required = false) String category) {
        return JsonResult.success("查询成功", brandService.getBrandTree(category));
    }

}
