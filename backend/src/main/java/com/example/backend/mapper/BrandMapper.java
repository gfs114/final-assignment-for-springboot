package com.example.backend.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.backend.entity.Brand;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface BrandMapper extends BaseMapper<Brand> {

    @Select("SELECT COUNT(*) FROM brands WHERE name = #{name}")
    long countAllByName(@Param("name") String name);

    @Select("SELECT COUNT(*) FROM brands WHERE name = #{name} AND id <> #{id}")
    long countAllByNameExcludeId(@Param("name") String name, @Param("id") Long id);

}
