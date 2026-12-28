package com.example.backend.service;

import com.example.backend.vo.ChipGraphVO;

/**
 * 芯片与整机关系图谱服务，聚合芯片厂商泳道、制程世代、搭载整机价格带与同代竞品推荐。
 */
public interface ChipGraphService {

    ChipGraphVO getChipGraph(String category);

    void evictChipGraphCache();

}
