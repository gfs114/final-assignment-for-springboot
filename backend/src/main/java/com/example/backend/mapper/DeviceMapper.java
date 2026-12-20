package com.example.backend.mapper;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.backend.entity.Device;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;
import java.util.Map;

@Mapper
public interface DeviceMapper extends BaseMapper<Device> {

    // 引用设备前与删除操作竞争同一条记录，等待后按最新的逻辑删除状态判断。
    default Device lockActiveById(Long id) {
        return selectOne(new LambdaQueryWrapper<Device>().eq(Device::getId, id).last("FOR UPDATE"));
    }

    @Select("SELECT COUNT(*) FROM devices WHERE slug = #{slug}")
    long countAllBySlug(@Param("slug") String slug);

    @Select("SELECT COUNT(*) FROM devices WHERE slug = #{slug} AND id <> #{id}")
    long countAllBySlugExcludeId(@Param("slug") String slug, @Param("id") Long id);

    @Select("SELECT COUNT(*) FROM devices WHERE category = #{category} AND name = #{name}")
    long countAllByCategoryAndName(@Param("category") String category, @Param("name") String name);

    @Select("SELECT COUNT(*) FROM devices WHERE category = #{category} AND name = #{name} AND id <> #{id}")
    long countAllByCategoryAndNameExcludeId(@Param("category") String category, @Param("name") String name, @Param("id") Long id);

    @Select("SELECT category, COUNT(*) AS cnt FROM devices WHERE deleted = 0 GROUP BY category")
    List<Map<String, Object>> countGroupByCategory();

    @Select("SELECT brand, COUNT(*) AS cnt FROM devices WHERE deleted = 0 AND (#{category} IS NULL OR #{category} = '' OR category = #{category}) GROUP BY brand")
    List<Map<String, Object>> countDirectByBrand(@Param("category") String category);

    // 一次分组统计整棵树，同一设备的品牌、父品牌或根品牌重合时只计一次。
    @Select("SELECT b.name AS brand, COUNT(*) AS cnt FROM brands b JOIN devices d " +
            "ON b.name IN (d.brand, d.parent_brand, d.root_brand) " +
            "WHERE b.deleted = 0 AND d.deleted = 0 AND (#{category} IS NULL OR d.category = #{category}) GROUP BY b.name")
    List<Map<String, Object>> countHierarchyByBrand(@Param("category") String category);

    @Select("SELECT COUNT(*) FROM devices WHERE deleted = 0 AND (brand = #{brandName} OR parent_brand = #{brandName} OR root_brand = #{brandName}) AND (#{category} IS NULL OR #{category} = '' OR category = #{category})")
    long countByBrandHierarchy(@Param("brandName") String brandName, @Param("category") String category);

    @Select("SELECT id, slug, category, brand, parent_brand, root_brand, name, released, price, price_value, summary, image FROM devices WHERE deleted = 0 AND category IN ('phones','tablets','laptops') AND CAST(specs AS CHAR) LIKE CONCAT('%', #{chipKeyword}, '%') ORDER BY released DESC, id DESC LIMIT #{limit}")
    List<Device> findDevicesByChipKeyword(@Param("chipKeyword") String chipKeyword, @Param("limit") int limit);

}
