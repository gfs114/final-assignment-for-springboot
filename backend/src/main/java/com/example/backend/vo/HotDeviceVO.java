package com.example.backend.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 后台真实热度榜单项，只承载 Redis ZSet 中实际产生过行为分数的设备。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class HotDeviceVO {

    private Long id;
    private String slug;
    private String name;
    private String brand;
    private String category;
    private String price;
    private String image;
    private Long heatScore;

}
