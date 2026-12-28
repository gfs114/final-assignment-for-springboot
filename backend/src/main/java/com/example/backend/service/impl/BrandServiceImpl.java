package com.example.backend.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.example.backend.common.PageVO;
import com.example.backend.common.SlugValidator;
import com.example.backend.common.StorageUrlNormalizer;
import com.example.backend.dto.BrandSaveDTO;
import com.example.backend.entity.Brand;
import com.example.backend.entity.Device;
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
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 品牌管理业务实现，负责品牌树组装、Redis 缓存读写以及品牌改名/层级调整/删除时的关联完整性维护。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BrandServiceImpl extends ServiceImpl<BrandMapper, Brand> implements BrandService {

    private static final String BRAND_TREE_PREFIX = "brand:tree:";
    private static final String DEVICE_ID_CACHE_PATTERN = "device:id:*";
    private static final String DEVICE_SLUG_CACHE_PATTERN = "device:slug:*";
    private static final int CACHE_TTL_SECONDS = 3600;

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

        String revision = redisUtils.catalogRevision();
        List<Brand> allBrands = list(new LambdaQueryWrapper<Brand>()
                .orderByAsc(Brand::getSortOrder)
                .orderByAsc(Brand::getId));
        Map<String, Long> directCounts = loadCounts(deviceMapper.countDirectByBrand(normalizedCategory));
        Map<String, Long> hierarchyCounts = loadCounts(deviceMapper.countHierarchyByBrand(normalizedCategory));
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
                node.setDeviceCount(hierarchyCounts.getOrDefault(node.getName(), 0L));
            }
        }

        List<BrandTreeVO> result = normalizedCategory != null ? pruneEmptyNodes(roots) : roots;
        try {
            redisUtils.fillCatalog(revision, result, CACHE_TTL_SECONDS, cacheKey);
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
        BrandTreeVO info = toVO(brand, deviceMapper.countByBrandHierarchy(brand.getName(), null));
        info.setDirectDeviceCount(deviceMapper.selectCount(new LambdaQueryWrapper<Device>().eq(Device::getBrand, brand.getName())));
        return info;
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
        Map<String, Long> directCounts = loadCounts(deviceMapper.countDirectByBrand(null));
        List<BrandTreeVO> records = new ArrayList<>(page.getRecords().size());
        for (Brand brand : page.getRecords()) {
            records.add(toVO(brand, directCounts.getOrDefault(brand.getName(), 0L)));
        }
        return PageVO.of(page, records);
    }

    /**
     * 新增品牌并校验父品牌存在性，自动推导所属根品牌与层级。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public BrandTreeVO createBrand(BrandSaveDTO dto) {
        String name = dto.getName().trim();
        if (baseMapper.countAllByName(name) > 0) {
            throw new BusinessException(400, "品牌名称已存在（含已删除历史记录），请更换名称");
        }
        Brand brand = new Brand();
        applyDto(brand, dto, name, null, null);
        brand.setDeleted(0);
        save(brand);
        redisUtils.afterCommit(this::evictBrandAndDeviceDetailCaches);
        return toVO(brand, 0L);
    }

    /**
     * 更新品牌并在同一事务中同步联动子品牌与设备归属：
     * 1. 禁止自引用、不存在的父品牌或形成父子环；
     * 2. 品牌改名时联动更新子品牌 parent_name/root_name 及设备表 brand/parent_brand/root_brand；
     * 3. 层级变化时递归刷新子孙品牌 root_name/level，并仅更新匹配原父归属的设备以保留历史独立归属；
     * 4. 清理品牌树及所有设备详情缓存，避免详情页继续展示旧品牌信息。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public BrandTreeVO updateBrand(Long id, BrandSaveDTO dto) {
        Brand existing = getOne(new LambdaQueryWrapper<Brand>().eq(Brand::getId, id).last("FOR UPDATE"));
        if (existing == null) {
            throw new ResourceNotFoundException("品牌", "id", id);
        }
        String oldName = existing.getName();
        String oldParent = existing.getParentName();
        String oldRoot = existing.getRootName();
        Integer oldLevel = existing.getLevel();
        String oldFrom = existing.getEffectiveFrom();
        String oldTo = existing.getEffectiveTo();
        String name = dto.getName().trim();
        if (baseMapper.countAllByNameExcludeId(name, id) > 0) {
            throw new BusinessException(400, "品牌名称已存在（含已删除历史记录），请更换名称");
        }
        applyDto(existing, dto, name, id, oldName);
        updateById(existing);

        if (!oldName.equals(name)) {
            update(null, new LambdaUpdateWrapper<Brand>()
                    .eq(Brand::getParentName, oldName)
                    .set(Brand::getParentName, name));
            update(null, new LambdaUpdateWrapper<Brand>()
                    .eq(Brand::getRootName, oldName)
                    .set(Brand::getRootName, name));
            deviceMapper.update(null, deviceChange()
                    .eq(Device::getBrand, oldName)
                    .set(Device::getBrand, name));
            deviceMapper.update(null, deviceChange()
                    .eq(Device::getParentBrand, oldName)
                    .set(Device::getParentBrand, name));
            deviceMapper.update(null, deviceChange()
                    .eq(Device::getRootBrand, oldName)
                    .set(Device::getRootBrand, name));
        }

        String newParent = existing.getParentName();
        String newRoot = existing.getRootName();
        Integer newLevel = existing.getLevel();
        boolean hierarchyChanged = !Objects.equals(oldParent, newParent)
                || !Objects.equals(oldRoot, newRoot) || !Objects.equals(oldLevel, newLevel);
        if (hierarchyChanged || !Objects.equals(oldFrom, existing.getEffectiveFrom())
                || !Objects.equals(oldTo, existing.getEffectiveTo())) {
            syncDeviceWindow(existing, oldParent);
        }
        if (hierarchyChanged) {
            String effectiveOldRoot = oldName.equals(oldRoot) ? name : oldRoot;
            cascadeDescendantHierarchy(name, newRoot, newLevel != null ? newLevel : 1, effectiveOldRoot);
        }

        redisUtils.afterCommit(this::evictBrandAndDeviceDetailCaches);
        long count = deviceMapper.countByBrandHierarchy(existing.getName(), null);
        return toVO(existing, count);
    }

    /**
     * 逻辑删除品牌前校验关联约束：仍存在子品牌或被在库设备引用时拒绝删除。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteBrand(Long id) {
        Brand existing = getOne(new LambdaQueryWrapper<Brand>().eq(Brand::getId, id).last("FOR UPDATE"));
        if (existing == null) {
            throw new ResourceNotFoundException("品牌", "id", id);
        }
        long childBrandCount = count(new LambdaQueryWrapper<Brand>()
                .eq(Brand::getParentName, existing.getName()));
        if (childBrandCount > 0) {
            throw new BusinessException(400, "该品牌下仍有子品牌，请先调整或删除子品牌后再操作");
        }
        long referencedDevices = deviceMapper.countByBrandHierarchy(existing.getName(), null);
        if (referencedDevices > 0) {
            throw new BusinessException(400, "该品牌仍关联 " + referencedDevices + " 台设备，无法删除");
        }
        removeById(id);
        redisUtils.afterCommit(this::evictBrandAndDeviceDetailCaches);
    }

    @Override
    public void evictBrandCache() {
        redisUtils.invalidateCatalogRevision();
        try {
            redisUtils.deleteByPattern(BRAND_TREE_PREFIX + "*");
        } catch (Exception ex) {
            log.warn("清理品牌缓存失败: {}", ex.getMessage());
        }
    }

    private void evictBrandAndDeviceDetailCaches() {
        evictBrandCache();
        try {
            redisUtils.deleteByPattern(DEVICE_ID_CACHE_PATTERN);
            redisUtils.deleteByPattern(DEVICE_SLUG_CACHE_PATTERN);
        } catch (Exception ex) {
            log.warn("清理品牌关联设备详情缓存失败: {}", ex.getMessage());
        }
    }

    // 生效区间变化时，同时处理从独立期转入和从子品牌转出的设备，保留另外指定父品牌的记录。
    private void syncDeviceWindow(Brand brand, String oldParent) {
        List<Device> devices = deviceMapper.selectList(new LambdaQueryWrapper<Device>()
                .select(Device::getId, Device::getReleased, Device::getParentBrand, Device::getRootBrand)
                .eq(Device::getBrand, brand.getName()));
        List<Long> attached = new ArrayList<>();
        List<Long> independent = new ArrayList<>();
        for (Device device : devices) {
            if (device.getParentBrand() != null && !Objects.equals(device.getParentBrand(), oldParent)) {
                continue;
            }
            boolean active = brand.appliesTo(device.getReleased());
            String parent = active ? brand.getParentName() : null;
            String root = active ? brand.getRootName() : brand.getName();
            if (!Objects.equals(parent, device.getParentBrand()) || !Objects.equals(root, device.getRootBrand())) {
                (active ? attached : independent).add(device.getId());
            }
        }
        updateDeviceHierarchy(attached, brand.getParentName(), brand.getRootName());
        updateDeviceHierarchy(independent, null, brand.getName());
    }

    // 品牌级联也会改动设备编辑页的回填字段，使改名前打开的表单失效。
    private LambdaUpdateWrapper<Device> deviceChange() {
        return new LambdaUpdateWrapper<Device>().setSql("edit_version = edit_version + 1");
    }

    private void updateDeviceHierarchy(List<Long> ids, String parent, String root) {
        if (!ids.isEmpty()) {
            deviceMapper.update(null, deviceChange().in(Device::getId, ids)
                    .set(Device::getParentBrand, parent).set(Device::getRootBrand, root));
        }
    }

    private void applyDto(Brand brand, BrandSaveDTO dto, String name, Long currentId, String oldName) {
        String parentName = (dto.getParentName() != null && !dto.getParentName().isBlank())
                ? dto.getParentName().trim() : null;
        String rootName;
        int resolvedLevel;
        if (parentName != null) {
            if (parentName.equals(name) || (oldName != null && parentName.equals(oldName))) {
                throw new BusinessException(400, "父品牌不能设置为品牌自身");
            }
            Brand parent = getOne(new LambdaQueryWrapper<Brand>().eq(Brand::getName, parentName).last("FOR UPDATE"));
            if (parent == null) {
                throw new BusinessException(400, "指定的父品牌不存在：" + parentName);
            }
            validateNoHierarchyCycle(parent, currentId, oldName, name);
            parentName = parent.getName();
            rootName = (parent.getRootName() != null && !parent.getRootName().isBlank())
                    ? parent.getRootName() : parent.getName();
            resolvedLevel = (parent.getLevel() != null ? parent.getLevel() : 1) + 1;
        } else {
            rootName = name;
            resolvedLevel = 1;
        }
        checkLevel(resolvedLevel);
        brand.setName(name);
        brand.setParentName(parentName);
        brand.setRootName(rootName);
        brand.setLevel(resolvedLevel);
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

    private void checkLevel(int level) {
        if (level > 3) {
            throw new BusinessException(400, "品牌最多支持三级，请检查父品牌和下属品牌层级");
        }
    }

    private void validateNoHierarchyCycle(Brand parent, Long currentId, String oldName, String newName) {
        Set<String> visited = new HashSet<>();
        Brand cursor = parent;
        while (cursor != null) {
            if ((currentId != null && currentId.equals(cursor.getId()))
                    || newName.equals(cursor.getName())
                    || (oldName != null && oldName.equals(cursor.getName()))) {
                throw new BusinessException(400, "父子品牌层级不能形成循环引用");
            }
            if (!visited.add(cursor.getName())) {
                throw new BusinessException(400, "现有父品牌层级存在环路，请先修正上级品牌");
            }
            String nextParent = cursor.getParentName();
            if (nextParent == null || nextParent.isBlank()) {
                break;
            }
            cursor = getOne(new LambdaQueryWrapper<Brand>().eq(Brand::getName, nextParent));
        }
    }

    /**
     * 递归刷新子孙品牌的 root_name 与 level，并始终按顶层变更前的 expectedOldRoot 更新对应设备的 root_brand，
     * 避免三级及以上品牌（如中兴 -> 努比亚 -> 红魔）在递归时错把直接父品牌当成旧根品牌导致漏更新。
     */
    private void cascadeDescendantHierarchy(String parentName, String newRoot, int parentLevel, String expectedOldRoot) {
        List<Brand> children = list(new LambdaQueryWrapper<Brand>().eq(Brand::getParentName, parentName)
                .orderByAsc(Brand::getId).last("FOR UPDATE"));
        for (Brand child : children) {
            int childLevel = parentLevel + 1;
            // 移动整棵子树时也要检查最深后代，超限由外层事务回滚。
            checkLevel(childLevel);
            update(null, new LambdaUpdateWrapper<Brand>()
                    .eq(Brand::getId, child.getId())
                    .set(Brand::getRootName, newRoot)
                    .set(Brand::getLevel, childLevel));
            if (expectedOldRoot != null && !expectedOldRoot.equals(newRoot)) {
                deviceMapper.update(null, deviceChange()
                        .eq(Device::getBrand, child.getName())
                        .eq(Device::getParentBrand, parentName)
                        .eq(Device::getRootBrand, expectedOldRoot)
                        .set(Device::getRootBrand, newRoot));
            }
            cascadeDescendantHierarchy(child.getName(), newRoot, childLevel, expectedOldRoot);
        }
    }

    private Map<String, Long> loadCounts(List<Map<String, Object>> rows) {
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
        vo.setDirectDeviceCount(deviceCount);
        vo.setChildren(new ArrayList<>());
        return vo;
    }

}
