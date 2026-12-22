package com.example.backend.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.backend.entity.AiRuntimeConfig;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

/** AI 运行时配置表 Mapper，支持单行配置读取与排他行锁更新。 */
@Mapper
public interface AiRuntimeConfigMapper extends BaseMapper<AiRuntimeConfig> {

    @Select("SELECT * FROM ai_runtime_config WHERE id = 1")
    AiRuntimeConfig selectSingleton();

    @Select("SELECT * FROM ai_runtime_config WHERE id = 1 FOR UPDATE")
    AiRuntimeConfig selectSingletonForUpdate();

}
