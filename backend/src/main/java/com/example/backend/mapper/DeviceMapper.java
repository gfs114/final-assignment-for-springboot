package com.example.backend.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.backend.entity.Device;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;
import java.util.Map;

@Mapper
public interface DeviceMapper extends BaseMapper<Device> {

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

    @Select("SELECT COUNT(*) FROM devices WHERE deleted = 0 AND (brand = #{brandName} OR parent_brand = #{brandName} OR root_brand = #{brandName}) AND (#{category} IS NULL OR #{category} = '' OR category = #{category})")
    long countByBrandHierarchy(@Param("brandName") String brandName, @Param("category") String category);

    @Select("SELECT id, slug, category, brand, parent_brand, root_brand, name, released, price, price_value, summary, image FROM devices WHERE deleted = 0 AND category IN ('phones','tablets','laptops') AND CAST(specs AS CHAR) LIKE CONCAT('%', #{chipKeyword}, '%') ORDER BY released DESC, id DESC LIMIT #{limit}")
    List<Device> findDevicesByChipKeyword(@Param("chipKeyword") String chipKeyword, @Param("limit") int limit);

}
