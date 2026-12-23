package com.example.backend.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/** 按主题归并的详细规格分组。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class DeviceSpecSectionVO {

    private String title;
    private List<DeviceSpecItemVO> items;

}
