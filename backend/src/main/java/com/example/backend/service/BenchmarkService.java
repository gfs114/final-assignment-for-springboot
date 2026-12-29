package com.example.backend.service;

import com.example.backend.vo.BenchmarkCurve;
import com.example.backend.vo.BenchmarkResultVO;
import com.example.backend.vo.BenchmarkViewVOs;

import java.math.BigDecimal;
import java.util.List;

/** 提供分离的设备测试索引、按需加载的曲线、排行榜及 2026 手机大横评实验室数据服务。 */
public interface BenchmarkService {
    List<BenchmarkResultVO> forDevice(long deviceId);
    BenchmarkCurve curve(int seriesId);

    List<BenchmarkViewVOs.ChartMeta> listCharts();
    List<BenchmarkViewVOs.RankingRow> listRankings(String chartSlug, String metric);
    List<BenchmarkViewVOs.SeriesOption> listCurveSeries(String chartSlug);
    BenchmarkViewVOs.CurveResponse curveDetail(int seriesId);
    List<BenchmarkViewVOs.CurveResponse> curveBatch(List<Integer> seriesIds);
    BenchmarkViewVOs.AnalysisResponse analyzeCurves(List<Integer> seriesIds, String mode, BigDecimal targetValue);
    BenchmarkViewVOs.DeviceLabProfile deviceLabProfile(long deviceId);
    List<BenchmarkViewVOs.DeviceLabProfile> deviceLabBatch(List<Long> deviceIds);
    BenchmarkViewVOs.ShootoutOverview shootoutOverview(String sceneSlug, String batteryType);
}
