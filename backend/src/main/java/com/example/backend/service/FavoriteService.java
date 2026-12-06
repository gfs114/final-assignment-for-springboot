package com.example.backend.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.example.backend.common.PageVO;
import com.example.backend.entity.UserFavorite;
import com.example.backend.vo.DeviceBriefVO;

public interface FavoriteService extends IService<UserFavorite> {

    PageVO<DeviceBriefVO> pageFavorites(int pageNum, int pageSize);

    boolean isFavorited(Long deviceId);

    void addFavorite(Long deviceId);

    void removeFavorite(Long deviceId);

}
