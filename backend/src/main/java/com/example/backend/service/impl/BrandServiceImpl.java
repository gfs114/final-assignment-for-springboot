package com.example.backend.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.example.backend.common.PageVO;
import com.example.backend.common.SlugValidator;
import com.example.backend.common.StorageUrlNormalizer;
import com.example.backend.dto.BrandSaveDTO;
import com.example.backend.entity.Brand;
import com.example.backend.exception.BusinessException;
import com.example.backend.exception.ResourceNotFoundException;
import com.example.backend.mapper.BrandMapper;
import com.example.backend.mapper.DeviceMapper;
import com.example.backend.service.BrandService;
import com.example.backend.util.RedisUtils;
import com.example.backend.vo.BrandTreeVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

@Slf4j
@Service
@RequiredArgsConstructor
public class BrandServiceImpl extends ServiceImpl<BrandMapper, Brand> implements BrandService {

    private static final String BRAND_TREE_PREFIX = "brand:tree:";
    private static final long CACHE_TTL_SECONDS = 3600L;

    private final DeviceMapper deviceMapper;
    private final RedisUtils redisUtils;

    @Override
    @SuppressWarnings("unchecked")
    public List<BrandTreeVO> getBrandTree(String category) {
        String normalizedCategory = (category != null && !category.isBlank()) ? category.trim() : null;
        if (normalizedCategory != null) {
            SlugValidator.validateCategory(normalizedCategory);
        }
        String cacheKey = BRAND_TREE_PREFIX + (normalizedCategory != null ? normalizedCategory : "all");
        try {
            Object cached = redisUtils.get(cacheKey);
            if (cached instanceof List<?> list) {
                return (List<BrandTreeVO>) list;
            }
        } catch (Exception ex) {
            log.warn("读取品牌树缓存失败: {}", ex.getMessage());
        }

        List<Brand> allBrands = list(new LambdaQueryWrapper<Brand>()
                .orderByAsc(Brand::getSortOrder)
                .orderByAsc(Brand::getId));
        Map<String, Long> directCounts = loadDirectCounts(normalizedCategory);
        Map<String, BrandTreeVO> nodeMap = new LinkedHashMap<>();
        for (Brand brand : allBrands) {
            BrandTreeVO vo = toVO(brand, directCounts.getOrDefault(brand.getName(), 0L));
            nodeMap.put(brand.getName(), vo);
        }

        List<BrandTreeVO> roots = new ArrayList<>();
        for (BrandTreeVO node : nodeMap.values()) {
            String parentName = node.getParentName();
            if (parentName != null && !parentName.isBlank() && nodeMap.containsKey(parentName)) {
                nodeMap.get(parentName).getChildren().add(node);
            } else {
                roots.add(node);
            }
        }

        for (BrandTreeVO node : nodeMap.values()) {
            if (!node.getChildren().isEmpty()) {
                long hierarchyCount = deviceMapper.countByBrandHierarchy(node.getName(), normalizedCategory);
                node.setDeviceCount(hierarchyCount);
            }
        }

        List<BrandTreeVO> result = normalizedCategory != null ? pruneEmptyNodes(roots) : roots;
        try {
            redisUtils.set(cacheKey, result, CACHE_TTL_SECONDS, TimeUnit.SECONDS);
        } catch (Exception ex) {
            log.warn("写入品牌树缓存失败: {}", ex.getMessage());
        }
        return result;
    }

    @Override
    public BrandTreeVO findBrandInfoByName(String name) {
        if (name == null || name.isBlank()) {
            return null;
        }
        Brand brand = getOne(new LambdaQueryWrapper<Brand>().eq(Brand::getName, name));
        if (brand == null) {
            return null;
        }
        long count = deviceMapper.countByBrandHierarchy(brand.getName(), null);
        return toVO(brand, count);
    }

    @Override
    public PageVO<BrandTreeVO> pageAdminBrands(int pageNum, int pageSize, String keyword) {
        int safePage = Math.max(1, pageNum);
        int safeSize = Math.max(1, Math.min(100, pageSize));
        LambdaQueryWrapper<Brand> wrapper = new LambdaQueryWrapper<>();
        if (keyword != null && !keyword.isBlank()) {
            String kw = keyword.trim();
            wrapper.and(q -> q.like(Brand::getName, kw)
                    .or().like(Brand::getParentName, kw)
                    .or().like(Brand::getRootName, kw));
        }
        wrapper.orderByAsc(Brand::getSortOrder).orderByAsc(Brand::getId);
        Page<Brand> page = page(new Page<>(safePage, safeSize), wrapper);
        Map<String, Long> directCounts = loadDirectCounts(null);
        List<BrandTreeVO> records = new ArrayList<>(page.getRecords().size());
        for (Brand brand : page.getRecords()) {
            records.add(toVO(brand, directCounts.getOrDefault(brand.getName(), 0L)));
        }
        return PageVO.of(page, records);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public BrandTreeVO createBrand(BrandSaveDTO dto) {
        String name = dto.getName().trim();
        if (baseMapper.countAllByName(name) > 0) {
            throw new BusinessException(400, "品牌名称已存在（含已删除历史记录），请更换名称");
        }
        Brand brand = new Brand();
        applyDto(brand, dto, name);
        brand.setDeleted(0);
        save(brand);
        evictBrandCache();
        return toVO(brand, 0L);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public BrandTreeVO updateBrand(Long id, BrandSaveDTO dto) {
        Brand existing = getById(id);
        if (existing == null) {
            throw new ResourceNotFoundException("品牌", "id", id);
        }
        String name = dto.getName().trim();
        if (baseMapper.countAllByNameExcludeId(name, id) > 0) {
            throw new BusinessException(400, "品牌名称已存在（含已删除历史记录），请更换名称");
        }
        applyDto(existing, dto, name);
        updateById(existing);
        evictBrandCache();
        long count = deviceMapper.countByBrandHierarchy(existing.getName(), null);
        return toVO(existing, count);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteBrand(Long id) {
        Brand existing = getById(id);
        if (existing == null) {
            throw new ResourceNotFoundException("品牌", "id", id);
        }
        removeById(id);
        evictBrandCache();
    }

    @Override
    public void evictBrandCache() {
        try {
            redisUtils.deleteByPattern(BRAND_TREE_PREFIX + "*");
        } catch (Exception ex) {
            log.warn("清理品牌缓存失败: {}", ex.getMessage());
        }
    }

    private void applyDto(Brand brand, BrandSaveDTO dto, String name) {
        String parentName = (dto.getParentName() != null && !dto.getParentName().isBlank())
                ? dto.getParentName().trim() : null;
        String rootName;
        if (dto.getRootName() != null && !dto.getRootName().isBlank()) {
            rootName = dto.getRootName().trim();
        } else if (parentName != null) {
            Brand parent = getOne(new LambdaQueryWrapper<Brand>().eq(Brand::getName, parentName));
            rootName = (parent != null && parent.getRootName() != null && !parent.getRootName().isBlank())
                    ? parent.getRootName() : parentName;
        } else {
            rootName = name;
        }
        brand.setName(name);
        brand.setParentName(parentName);
        brand.setRootName(rootName);
        brand.setLevel(dto.getLevel() != null ? dto.getLevel() : (parentName == null ? 1 : 2));
        brand.setRelationType(dto.getRelationType() != null && !dto.getRelationType().isBlank()
                ? dto.getRelationType().trim() : "independent");
        brand.setRelationNote(dto.getRelationNote() != null ? dto.getRelationNote().trim() : "");
        brand.setEffectiveFrom(dto.getEffectiveFrom() != null && !dto.getEffectiveFrom().isBlank()
                ? dto.getEffectiveFrom().trim() : null);
        brand.setEffectiveTo(dto.getEffectiveTo() != null && !dto.getEffectiveTo().isBlank()
                ? dto.getEffectiveTo().trim() : null);
        brand.setLogo(dto.getLogo() != null && !dto.getLogo().isBlank() ? dto.getLogo().trim() : null);
        brand.setSortOrder(dto.getSortOrder() != null ? dto.getSortOrder() : 0);
    }

    private Map<String, Long> loadDirectCounts(String category) {
        List<Map<String, Object>> rows = deviceMapper.countDirectByBrand(category);
        Map<String, Long> counts = new LinkedHashMap<>();
        for (Map<String, Object> row : rows) {
            Object brandObj = row.get("brand");
            Object cntObj = row.get("cnt");
            if (brandObj != null && cntObj instanceof Number num) {
                counts.put(brandObj.toString(), num.longValue());
            }
        }
        return counts;
    }

    private List<BrandTreeVO> pruneEmptyNodes(List<BrandTreeVO> nodes) {
        List<BrandTreeVO> kept = new ArrayList<>();
        for (BrandTreeVO node : nodes) {
            List<BrandTreeVO> keptChildren = pruneEmptyNodes(node.getChildren());
            node.setChildren(keptChildren);
            long count = node.getDeviceCount() != null ? node.getDeviceCount() : 0L;
            if (count > 0 || !keptChildren.isEmpty()) {
                kept.add(node);
            }
        }
        return kept;
    }

    private BrandTreeVO toVO(Brand brand, long deviceCount) {
        BrandTreeVO vo = new BrandTreeVO();
        vo.setId(brand.getId());
        vo.setName(brand.getName());
        vo.setParentName(brand.getParentName());
        vo.setRootName(brand.getRootName());
        vo.setLevel(brand.getLevel());
        vo.setRelationType(brand.getRelationType());
        vo.setRelationNote(brand.getRelationNote());
        vo.setEffectiveFrom(brand.getEffectiveFrom());
        vo.setEffectiveTo(brand.getEffectiveTo());
        vo.setLogo(StorageUrlNormalizer.normalize(brand.getLogo()));
        vo.setSortOrder(brand.getSortOrder());
        vo.setDeviceCount(deviceCount);
        vo.setChildren(new ArrayList<>());
        return vo;
    }

}
