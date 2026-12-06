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
