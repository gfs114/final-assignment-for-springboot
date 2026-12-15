package com.example.backend.controller;

import com.example.backend.common.JsonResult;
import com.example.backend.common.PageVO;
import com.example.backend.service.FavoriteService;
import com.example.backend.vo.DeviceBriefVO;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/user/favorites")
@RequiredArgsConstructor
public class FavoriteController {

    private final FavoriteService favoriteService;

    @GetMapping
    public JsonResult<PageVO<DeviceBriefVO>> pageFavorites(
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "20") int pageSize) {
        return JsonResult.success("查询成功", favoriteService.pageFavorites(pageNum, pageSize));
    }

    @GetMapping("/ids")
    public JsonResult<List<Long>> listFavoriteIds() {
        return JsonResult.success("查询成功", favoriteService.listFavoriteDeviceIds());
    }

    @GetMapping("/check/{deviceId}")
    public JsonResult<Map<String, Boolean>> checkFavorite(@PathVariable Long deviceId) {
        return JsonResult.success("查询成功", Map.of("favorited", favoriteService.isFavorited(deviceId)));
    }

    @PostMapping("/{deviceId}")
    public JsonResult<Map<String, Boolean>> addFavorite(@PathVariable Long deviceId) {
        favoriteService.addFavorite(deviceId);
        return JsonResult.success("收藏成功", Map.of("favorited", true));
    }

    @DeleteMapping("/{deviceId}")
    public JsonResult<Map<String, Boolean>> removeFavorite(@PathVariable Long deviceId) {
        favoriteService.removeFavorite(deviceId);
        return JsonResult.success("已取消收藏", Map.of("favorited", false));
    }

}
