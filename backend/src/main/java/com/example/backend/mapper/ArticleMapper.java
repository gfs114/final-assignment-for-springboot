package com.example.backend.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.backend.entity.Article;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface ArticleMapper extends BaseMapper<Article> {

    // 显式保留 updated_at 原值，避免 MySQL ON UPDATE CURRENT_TIMESTAMP 因阅读计数误改后台“最近更新”排序
    @Update("UPDATE articles SET view_count = view_count + 1, updated_at = updated_at WHERE id = #{id} AND deleted = 0")
    int incrementViewCount(@Param("id") Long id);

}
