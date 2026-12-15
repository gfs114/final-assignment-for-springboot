package com.example.backend.config;

import com.baomidou.mybatisplus.core.handlers.MetaObjectHandler;
import org.apache.ibatis.reflection.MetaObject;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * MyBatis-Plus 公共字段自动填充器，负责在新增和更新时写入 createdAt、updatedAt 与 uploadTime。
 */
@Component
public class MyMetaObjectHandler implements MetaObjectHandler {

    @Override
    public void insertFill(MetaObject metaObject) {
        LocalDateTime now = LocalDateTime.now();
        this.strictInsertFill(metaObject, "createdAt", LocalDateTime.class, now);
        this.strictInsertFill(metaObject, "updatedAt", LocalDateTime.class, now);
        this.strictInsertFill(metaObject, "uploadTime", LocalDateTime.class, now);
    }

    @Override
    public void updateFill(MetaObject metaObject) {
        // 实体经 getById 读取时 updatedAt 已带旧值，strictUpdateFill 会跳过非空字段，故显式覆写为当前时间
        if (metaObject.hasSetter("updatedAt")) {
            this.setFieldValByName("updatedAt", LocalDateTime.now(), metaObject);
        }
    }

}
