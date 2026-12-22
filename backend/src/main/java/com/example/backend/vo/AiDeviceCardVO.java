package com.example.backend.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** AI 回答附带的真实站内设备卡片，全部字段来自数据库而非模型杜撰。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class AiDeviceCardVO {

    private Long id;
    private String slug;
    private String name;
    private String brand;
    private String category;
    private String price;
    private String image;

}
