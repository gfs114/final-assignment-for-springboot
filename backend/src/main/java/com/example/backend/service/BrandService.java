package com.example.backend.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.example.backend.common.PageVO;
import com.example.backend.dto.BrandSaveDTO;
import com.example.backend.entity.Brand;
import com.example.backend.vo.BrandTreeVO;

import java.util.List;

public interface BrandService extends IService<Brand> {

    List<BrandTreeVO> getBrandTree(String category);

    BrandTreeVO findBrandInfoByName(String name);

    PageVO<BrandTreeVO> pageAdminBrands(int pageNum, int pageSize, String keyword);

    BrandTreeVO createBrand(BrandSaveDTO dto);

    BrandTreeVO updateBrand(Long id, BrandSaveDTO dto);

    void deleteBrand(Long id);

    void evictBrandCache();

}
