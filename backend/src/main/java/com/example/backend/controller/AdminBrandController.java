package com.example.backend.controller;

import com.example.backend.common.JsonResult;
import com.example.backend.common.PageVO;
import com.example.backend.dto.BrandSaveDTO;
import com.example.backend.service.BrandService;
import com.example.backend.vo.BrandTreeVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 管理端品牌维护接口，负责品牌分页管理、层级校验及改名/删除关联保护。
 */
@RestController
@RequestMapping("/api/admin/brands")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class AdminBrandController {

    private final BrandService brandService;

    @GetMapping
    public JsonResult<PageVO<BrandTreeVO>> listBrands(
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "100") int pageSize,
            @RequestParam(required = false) String keyword) {
        return JsonResult.success("查询成功", brandService.pageAdminBrands(pageNum, pageSize, keyword));
    }

    @PostMapping
    public JsonResult<BrandTreeVO> createBrand(@Valid @RequestBody BrandSaveDTO dto) {
        return JsonResult.success("创建成功", brandService.createBrand(dto));
    }

    @PutMapping("/{id}")
    public JsonResult<BrandTreeVO> updateBrand(@PathVariable Long id, @Valid @RequestBody BrandSaveDTO dto) {
        return JsonResult.success("更新成功", brandService.updateBrand(id, dto));
    }

    @DeleteMapping("/{id}")
    public JsonResult<Void> deleteBrand(@PathVariable Long id) {
        brandService.deleteBrand(id);
        return JsonResult.success("删除成功");
    }

}
