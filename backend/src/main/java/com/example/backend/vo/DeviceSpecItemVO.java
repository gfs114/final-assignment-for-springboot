package com.example.backend.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 单条详细规格参数项。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class DeviceSpecItemVO {

    private String label;
    private String value;

}
