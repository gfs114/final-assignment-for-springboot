package com.example.backend.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.example.backend.common.PageVO;
import com.example.backend.entity.UserFavorite;
import com.example.backend.vo.DeviceBriefVO;

import java.util.List;

/** 收藏操作限定在当前账号内，重复收藏或重复取消均保持目标状态，并支持记录主键与递增版本号的双向 CAS 防覆盖。 */
public interface FavoriteService extends IService<UserFavorite> {

    record FavoriteStateResult(boolean favorited, Long favoriteId, long version, boolean changed, boolean conflict) {
    }

    PageVO<DeviceBriefVO> pageFavorites(int pageNum, int pageSize);

    List<Long> listFavoriteDeviceIds();

    boolean isFavorited(Long deviceId);

    FavoriteStateResult getFavoriteState(Long deviceId);

    void addFavorite(Long deviceId);

    default FavoriteStateResult addFavorite(Long deviceId, boolean onlyIfAbsent) {
        return addFavorite(deviceId, onlyIfAbsent, null);
    }

    FavoriteStateResult addFavorite(Long deviceId, boolean onlyIfAbsent, Long expectedVersion);

    void removeFavorite(Long deviceId);

    default FavoriteStateResult removeFavorite(Long deviceId, Long expectedFavoriteId) {
        return removeFavorite(deviceId, expectedFavoriteId, null);
    }

    FavoriteStateResult removeFavorite(Long deviceId, Long expectedFavoriteId, Long expectedVersion);

}
