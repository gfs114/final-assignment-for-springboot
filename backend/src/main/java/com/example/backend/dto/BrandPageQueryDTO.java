package com.example.backend.dto;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class BrandPageQueryDTO extends PageQueryDTO {

    private String keyword;

    public BrandPageQueryDTO() {
        setPageSize(100);
    }
}
