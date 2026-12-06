package com.example.backend.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class BrandTreeVO {

    private Long id;
    private String name;
    private String parentName;
    private String rootName;
    private Integer level;
    private String relationType;
    private String relationNote;
    private String effectiveFrom;
    private String effectiveTo;
    private String logo;
    private Integer sortOrder;
    private Long deviceCount;
    private List<BrandTreeVO> children = new ArrayList<>();

}
