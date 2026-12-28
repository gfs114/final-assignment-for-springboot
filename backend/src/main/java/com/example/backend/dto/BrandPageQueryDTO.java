package com.example.backend.dto;

import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

/** 后台品牌分页检索参数。 */
@Getter
@Setter
public class BrandPageQueryDTO extends PageQueryDTO {

    @Size(max = 50, message = "搜索关键词不能超过 50 个字符")
    private String keyword;

    public BrandPageQueryDTO() {
        setPageSize(100);
    }
}
