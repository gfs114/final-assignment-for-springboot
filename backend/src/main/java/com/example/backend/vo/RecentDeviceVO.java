package com.example.backend.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class RecentDeviceVO {

    private Long id;
    private String name;
    private String brand;
    private String image;
    private LocalDateTime updatedAt;

}
