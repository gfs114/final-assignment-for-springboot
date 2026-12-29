package com.example.backend.controller;

import com.example.backend.common.JsonResult;
import com.example.backend.service.BenchmarkService;
import com.example.backend.vo.BenchmarkViewVOs;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;

/**
 * 基准实测、能效曲线与 2026 手机大横评公开只读接口，供芯片图谱三视图、设备详情页、参数对比页与实测实验室使用。
 */
@RestController
@RequestMapping("/api/benchmarks")
@RequiredArgsConstructor
public class BenchmarkController {

    private final BenchmarkService benchmarkService;

    @GetMapping("/charts")
    public JsonResult<List<BenchmarkViewVOs.ChartMeta>> listCharts() {
        return JsonResult.success("查询成功", benchmarkService.listCharts());
    }

    @GetMapping("/charts/{slug}/rankings")
    public JsonResult<List<BenchmarkViewVOs.RankingRow>> listRankings(
            @PathVariable String slug,
            @RequestParam(required = false) String metric) {
        return JsonResult.success("查询成功", benchmarkService.listRankings(slug, metric));
    }

    @GetMapping("/charts/{slug}/series")
    public JsonResult<List<BenchmarkViewVOs.SeriesOption>> listSeries(@PathVariable String slug) {
        return JsonResult.success("查询成功", benchmarkService.listCurveSeries(slug));
    }

    @GetMapping("/curves/{seriesId}")
    public JsonResult<BenchmarkViewVOs.CurveResponse> getCurve(@PathVariable int seriesId) {
        return JsonResult.success("查询成功", benchmarkService.curveDetail(seriesId));
    }

    @GetMapping("/curves/batch")
    public JsonResult<List<BenchmarkViewVOs.CurveResponse>> getCurvesBatch(@RequestParam String ids) {
        return JsonResult.success("查询成功", benchmarkService.curveBatch(parseIntIds(ids)));
    }

    @GetMapping("/curves/analyze")
    public JsonResult<BenchmarkViewVOs.AnalysisResponse> analyzeCurves(
            @RequestParam String ids,
            @RequestParam(defaultValue = "power") String mode,
            @RequestParam BigDecimal value) {
        return JsonResult.success("计算成功", benchmarkService.analyzeCurves(parseIntIds(ids), mode, value));
    }

    @GetMapping("/devices/{deviceId}")
    public JsonResult<BenchmarkViewVOs.DeviceLabProfile> getDeviceLabProfile(@PathVariable long deviceId) {
        return JsonResult.success("查询成功", benchmarkService.deviceLabProfile(deviceId));
    }

    @GetMapping("/devices/batch")
    public JsonResult<List<BenchmarkViewVOs.DeviceLabProfile>> getDeviceLabBatch(@RequestParam String ids) {
        return JsonResult.success("查询成功", benchmarkService.deviceLabBatch(parseLongIds(ids)));
    }

    @GetMapping("/shootout/overview")
    public JsonResult<BenchmarkViewVOs.ShootoutOverview> getShootoutOverview(
            @RequestParam(required = false) String scene,
            @RequestParam(required = false) String batteryType) {
        return JsonResult.success("查询成功", benchmarkService.shootoutOverview(scene, batteryType));
    }

    private List<Integer> parseIntIds(String raw) {
        if (raw == null || raw.isBlank()) return List.of();
        return Arrays.stream(raw.split(","))
                .map(String::trim)
                .filter(s -> s.matches("\\d+"))
                .map(Integer::parseInt)
                .toList();
    }

    private List<Long> parseLongIds(String raw) {
        if (raw == null || raw.isBlank()) return List.of();
        return Arrays.stream(raw.split(","))
                .map(String::trim)
                .filter(s -> s.matches("\\d+"))
                .map(Long::parseLong)
                .toList();
    }
}
