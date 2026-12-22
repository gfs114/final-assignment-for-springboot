package com.example.backend.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/** 后台真实热度榜响应，通过 available 显式区分 Redis 不可用与尚无热度记录。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class HotRankingVO {

    private String category;
    private boolean available;
    private List<HotDeviceVO> items;

}
