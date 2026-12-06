package com.example.backend.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class CacheStatsVO {

    private Long totalKeys;
    private Long deviceKeys;
    private Long brandKeys;
    private Long statsKeys;
    private Long hotKeys;

}
