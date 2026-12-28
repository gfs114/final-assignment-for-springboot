package com.example.backend.service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.example.backend.common.PageVO;
import com.example.backend.dto.BrandSaveDTO;
import com.example.backend.entity.Brand;
import com.example.backend.vo.BrandTreeVO;

import java.util.List;

/** 品牌层级树查询、后台品牌维护及关联缓存清理服务接口。 */
public interface BrandService extends IService<Brand> {

    /** 父节点按品牌层级汇总设备数，叶子节点只统计直接归属的设备。 */
    List<BrandTreeVO> getBrandTree(String category);

    BrandTreeVO findBrandInfoByName(String name);

    PageVO<BrandTreeVO> pageAdminBrands(int pageNum, int pageSize, String keyword);

    BrandTreeVO createBrand(BrandSaveDTO dto);

    /** 调整归属时同步下属品牌和受影响的设备，移动后层级最多为三级。 */
    BrandTreeVO updateBrand(Long id, BrandSaveDTO dto);

    void deleteBrand(Long id);

    void evictBrandCache();

}
