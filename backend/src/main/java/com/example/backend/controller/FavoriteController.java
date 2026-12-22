package com.example.backend.controller;

import com.example.backend.common.JsonResult;
import com.example.backend.common.PageVO;
import com.example.backend.dto.PageQueryDTO;
import com.example.backend.service.FavoriteService;
import com.example.backend.vo.DeviceBriefVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 收藏归属取自当前登录身份，客户端只需指定目标设备，撤销场景可附带记录 ID 与版本号做双向 CAS 校验。 */
@RestController
@RequestMapping("/api/user/favorites")
@RequiredArgsConstructor
public class FavoriteController {

    private final FavoriteService favoriteService;

    @GetMapping
    public JsonResult<PageVO<DeviceBriefVO>> pageFavorites(@Valid @ModelAttribute PageQueryDTO query) {
        return JsonResult.success("查询成功", favoriteService.pageFavorites(
                query.getPageNum(), query.getPageSize()));
    }

    @GetMapping("/ids")
    public JsonResult<List<Long>> listFavoriteIds() {
        return JsonResult.success("查询成功", favoriteService.listFavoriteDeviceIds());
    }

    @GetMapping("/check/{deviceId}")
    public JsonResult<Map<String, Object>> checkFavorite(@PathVariable Long deviceId) {
        FavoriteService.FavoriteStateResult state = favoriteService.getFavoriteState(deviceId);
        return JsonResult.success("查询成功", toStatePayload(state, false));
    }

    @PostMapping("/{deviceId}")
    public JsonResult<Map<String, Object>> addFavorite(
            @PathVariable Long deviceId,
            @RequestParam(defaultValue = "false") boolean onlyIfAbsent,
            @RequestParam(required = false) Long expectedVersion) {
        FavoriteService.FavoriteStateResult state = favoriteService.addFavorite(deviceId, onlyIfAbsent, expectedVersion);
        String msg = state.conflict() ? "收藏状态已变更，未执行旧操作撤销" : (state.changed() ? "收藏成功" : "该设备已在收藏列表中");
        return JsonResult.success(msg, toStatePayload(state, true));
    }

    @DeleteMapping("/{deviceId}")
    public JsonResult<Map<String, Object>> removeFavorite(
            @PathVariable Long deviceId,
            @RequestParam(required = false) Long expectedFavoriteId,
            @RequestParam(required = false) Long expectedVersion) {
        FavoriteService.FavoriteStateResult state = favoriteService.removeFavorite(deviceId, expectedFavoriteId, expectedVersion);
        String msg = state.conflict() ? "收藏状态已变更，未执行旧操作撤销" : "已取消收藏";
        return JsonResult.success(msg, toStatePayload(state, true));
    }

    private Map<String, Object> toStatePayload(FavoriteService.FavoriteStateResult state, boolean includeFlags) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("favorited", state.favorited());
        payload.put("favoriteId", state.favoriteId());
        payload.put("version", state.version());
        if (includeFlags) {
            payload.put("changed", state.changed());
            payload.put("conflict", state.conflict());
        }
        return payload;
    }

}
