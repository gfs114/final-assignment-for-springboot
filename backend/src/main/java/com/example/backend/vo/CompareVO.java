package com.example.backend.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class CompareVO {

    private String category;
    private List<DeviceDetailVO> devices;
    private List<String> specKeys;

}
