package com.example.backend.vo;

import java.math.BigDecimal;
import java.util.List;

/**
 * 基准测试与 2026 大横评聚合展示 VO 集合，统一承载榜单、曲线、参考线计算与设备实验室档案。
 */
public final class BenchmarkViewVOs {

    private BenchmarkViewVOs() {
    }

    public record ChartMeta(String slug, String categoryKey, String categoryName, String title, String titleEn,
                            String chartType, String description, String xLabel, String xUnit, String yLabel,
                            String yUnit, String dataVersion, String sourceUrl, String config) {}

    public record RankingRow(int seriesId, Long deviceId, String deviceSlug, String deviceName, String deviceImage,
                             String brandGroup, String modelName, String chartSlug, String suite, String coreName,
                             String metric, String metricName, Integer rankNo, BigDecimal score, String unit,
                             String displayValue, String matchStatus, String flags, boolean blocked) {}

    public record SeriesOption(int seriesId, Long deviceId, String deviceSlug, String deviceName, String brandGroup,
                               String modelName, String chartSlug, String suite, String coreName, String coreGroup,
                               String curveMethod, String matchStatus, String flags, boolean blocked, String metadata) {}

    public record SeriesDetail(int seriesId, String modelName, String brandGroup, Long deviceId,
                               String deviceSlug, String flags) {}

    public record CurveResponse(BenchmarkCurve.Series series, String modelName, String brandGroup,
                                Long deviceId, String deviceSlug, BenchmarkCurve.Range recommendedRange,
                                List<BenchmarkCurve.Point> points, String flags) {}

    public record AnalysisItem(int seriesId, String modelName, String brandGroup, String coreName,
                               String method, boolean blocked, List<BenchmarkCurve.Reading> readings,
                               boolean multiSolution, String note) {}

    public record AnalysisResponse(String mode, BigDecimal targetValue, String xUnit, String yUnit,
                                   List<AnalysisItem> items) {}

    public record ShootoutGame(int id, String sceneSlug, String sceneName, String modelName, Long deviceId,
                               String deviceSlug, String deviceImage, String chipName, String resolution,
                               BigDecimal avgFps, BigDecimal low1Fps, BigDecimal powerW, BigDecimal maxTempC,
                               BigDecimal metricPrimary, BigDecimal metricSecondary, Integer sampleRateHz,
                               boolean disputed, String disputeReason, String note, int sortOrder) {}

    public record ShootoutBattery(int id, String tableType, String modelName, Long deviceId,
                                  String deviceSlug, String deviceImage, String brandGroup, Integer advertisedMah,
                                  Integer ratedMah, Integer measuredMah, BigDecimal reachPct, BigDecimal lockPct,
                                  String advertisedWatt, BigDecimal avgPower50W, String verdict, int sortOrder) {}

    public record ShootoutCamera(int id, String subjectType, String brand, String modelName, Long deviceId,
                                 String deviceSlug, String deviceImage, String lensRole, String focalLabel,
                                 String sensorInfo, Integer rawMtf50, boolean rawSharpened, BigDecimal readoutMs,
                                 String liveResolution, String note, int sortOrder) {}

    public record DeviceLabProfile(long deviceId, List<BenchmarkResultVO> benchmarks,
                                   List<CurveResponse> curves, List<ShootoutGame> gameMetrics,
                                   List<ShootoutBattery> batteryLab, List<ShootoutCamera> cameraLab) {}

    public record ShootoutOverview(List<ShootoutGame> gameMetrics, List<ShootoutBattery> batteryLab,
                                   List<ShootoutCamera> cameraLab) {}
}
