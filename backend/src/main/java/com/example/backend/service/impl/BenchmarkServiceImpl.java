package com.example.backend.service.impl;

import com.example.backend.exception.BusinessException;
import com.example.backend.exception.ResourceNotFoundException;
import com.example.backend.mapper.BenchmarkMapper;
import com.example.backend.mapper.ShootoutMapper;
import com.example.backend.service.BenchmarkService;
import com.example.backend.vo.BenchmarkCurve;
import com.example.backend.vo.BenchmarkResultVO;
import com.example.backend.vo.BenchmarkViewVOs;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 基准测试与 2026 大横评只读聚合服务：负责曲线清洗、同功耗/同性能参考线求值、天梯榜单与设备实验室档案组装。
 */
@Service
@Transactional(readOnly = true)
public class BenchmarkServiceImpl implements BenchmarkService {

    private static final int MAX_CURVE_BATCH = 16;
    private static final int MAX_DEVICE_BATCH = 4;

    private final BenchmarkMapper mapper;
    private final ShootoutMapper shootoutMapper;

    public BenchmarkServiceImpl(BenchmarkMapper mapper) {
        this(mapper, null);
    }

    @Autowired
    public BenchmarkServiceImpl(BenchmarkMapper mapper, ShootoutMapper shootoutMapper) {
        this.mapper = mapper;
        this.shootoutMapper = shootoutMapper;
    }

    @Override
    public List<BenchmarkResultVO> forDevice(long deviceId) {
        return mapper.findByDevice(deviceId);
    }

    @Override
    public BenchmarkCurve curve(int seriesId) {
        BenchmarkCurve.Series series = mapper.findSeries(seriesId);
        if (series == null) {
            throw new ResourceNotFoundException("测试曲线", "seriesId", seriesId);
        }
        return new BenchmarkCurve(series, mapper.findPoints(seriesId));
    }

    @Override
    public List<BenchmarkViewVOs.ChartMeta> listCharts() {
        return mapper.listCharts();
    }

    @Override
    public List<BenchmarkViewVOs.RankingRow> listRankings(String chartSlug, String metric) {
        if (chartSlug == null || chartSlug.isBlank()) {
            throw new BusinessException("图表标识不能为空");
        }
        return mapper.findRankingsByChart(chartSlug.trim(), metric == null ? null : metric.trim());
    }

    @Override
    public List<BenchmarkViewVOs.SeriesOption> listCurveSeries(String chartSlug) {
        if (chartSlug == null || chartSlug.isBlank()) {
            throw new BusinessException("图表标识不能为空");
        }
        return mapper.findCurveSeriesByChart(chartSlug.trim());
    }

    @Override
    public BenchmarkViewVOs.CurveResponse curveDetail(int seriesId) {
        BenchmarkCurve cleaned = curve(seriesId);
        BenchmarkViewVOs.SeriesDetail detail = mapper.findSeriesDetail(seriesId);
        String modelName = detail != null ? detail.modelName() : ("#" + seriesId);
        String brandGroup = detail != null ? detail.brandGroup() : "";
        Long deviceId = detail != null ? detail.deviceId() : null;
        String deviceSlug = detail != null ? detail.deviceSlug() : null;
        String flags = detail != null ? detail.flags() : null;
        return new BenchmarkViewVOs.CurveResponse(
                cleaned.series(),
                modelName,
                brandGroup,
                deviceId,
                deviceSlug,
                cleaned.recommendedWatts().orElse(null),
                cleaned.points(),
                flags
        );
    }

    @Override
    public List<BenchmarkViewVOs.CurveResponse> curveBatch(List<Integer> seriesIds) {
        if (seriesIds == null || seriesIds.isEmpty()) {
            return List.of();
        }
        Set<Integer> unique = new LinkedHashSet<>();
        for (Integer id : seriesIds) {
            if (id != null && id > 0) {
                unique.add(id);
                if (unique.size() >= MAX_CURVE_BATCH) break;
            }
        }
        List<BenchmarkViewVOs.CurveResponse> out = new ArrayList<>(unique.size());
        for (int id : unique) {
            try {
                out.add(curveDetail(id));
            } catch (ResourceNotFoundException | BusinessException ignored) {
                // 单条缺失或异常曲线不阻断其余曲线展示
            }
        }
        return out;
    }

    @Override
    public BenchmarkViewVOs.AnalysisResponse analyzeCurves(List<Integer> seriesIds, String mode, BigDecimal targetValue) {
        if (seriesIds == null || seriesIds.isEmpty()) {
            throw new BusinessException("请至少选择一条曲线进行分析");
        }
        if (targetValue == null || targetValue.signum() < 0) {
            throw new BusinessException("目标参考值必须是非负数");
        }
        String normalizedMode = "score".equalsIgnoreCase(mode) ? "score" : "power";
        List<BenchmarkViewVOs.CurveResponse> curves = curveBatch(seriesIds);
        if (curves.isEmpty()) {
            throw new BusinessException("未找到可分析的有效曲线");
        }
        String xUnit = curves.get(0).series().xUnit();
        String yUnit = curves.get(0).series().yUnit();
        List<BenchmarkViewVOs.AnalysisItem> items = new ArrayList<>(curves.size());
        for (BenchmarkViewVOs.CurveResponse item : curves) {
            BenchmarkCurve cleaned = new BenchmarkCurve(item.series(), item.points());
            boolean isScatter = "scatter_svg".equals(item.series().method());
            List<BenchmarkCurve.Reading> readings;
            String note = "";
            if ("power".equals(normalizedMode)) {
                readings = cleaned.read(targetValue).map(List::of).orElse(List.of());
                if (readings.isEmpty()) {
                    note = isScatter ? "离散实测点，该位置无对应实测记录" : "超出该曲线覆盖范围，不作外推";
                }
            } else {
                readings = cleaned.solveX(targetValue);
                if (readings.isEmpty()) {
                    note = isScatter ? "离散实测点，无匹配该性能分的实测点" : "曲线未达到或超出该性能区间";
                } else if (readings.size() > 1) {
                    note = "曲线存在性能回落，该分值对应多个功耗解";
                }
            }
            items.add(new BenchmarkViewVOs.AnalysisItem(
                    item.series().id(),
                    item.modelName(),
                    item.brandGroup(),
                    item.series().coreName(),
                    item.series().method(),
                    item.series().blocked(),
                    readings,
                    readings.size() > 1,
                    note
            ));
        }
        return new BenchmarkViewVOs.AnalysisResponse(normalizedMode, targetValue, xUnit, yUnit, items);
    }

    @Override
    public BenchmarkViewVOs.DeviceLabProfile deviceLabProfile(long deviceId) {
        List<BenchmarkResultVO> benchmarks = mapper.findByDevice(deviceId);
        // 提取该设备自身及芯片参考关联到的不重复曲线（每台设备上限 12 条，按需清洗返回）
        Set<Integer> curveIds = new LinkedHashSet<>();
        for (BenchmarkResultVO row : benchmarks) {
            if (row.method() != null && !row.method().isBlank()) {
                curveIds.add(row.seriesId());
                if (curveIds.size() >= 12) break;
            }
        }
        List<BenchmarkViewVOs.CurveResponse> curves = curveBatch(new ArrayList<>(curveIds));
        List<BenchmarkViewVOs.ShootoutGame> games = shootoutMapper != null ? shootoutMapper.findGameMetricsByDevice(deviceId) : List.of();
        List<BenchmarkViewVOs.ShootoutBattery> battery = shootoutMapper != null ? shootoutMapper.findBatteryLabByDevice(deviceId) : List.of();
        List<BenchmarkViewVOs.ShootoutCamera> camera = shootoutMapper != null ? shootoutMapper.findCameraLabByDevice(deviceId) : List.of();
        return new BenchmarkViewVOs.DeviceLabProfile(deviceId, benchmarks, curves, games, battery, camera);
    }

    @Override
    public List<BenchmarkViewVOs.DeviceLabProfile> deviceLabBatch(List<Long> deviceIds) {
        if (deviceIds == null || deviceIds.isEmpty()) {
            return List.of();
        }
        Set<Long> unique = new LinkedHashSet<>();
        for (Long id : deviceIds) {
            if (id != null && id > 0) {
                unique.add(id);
                if (unique.size() >= MAX_DEVICE_BATCH) break;
            }
        }
        List<BenchmarkViewVOs.DeviceLabProfile> out = new ArrayList<>(unique.size());
        for (long id : unique) {
            out.add(deviceLabProfile(id));
        }
        return out;
    }

    @Override
    public BenchmarkViewVOs.ShootoutOverview shootoutOverview(String sceneSlug, String batteryType) {
        if (shootoutMapper == null) {
            return new BenchmarkViewVOs.ShootoutOverview(List.of(), List.of(), List.of());
        }
        return new BenchmarkViewVOs.ShootoutOverview(
                shootoutMapper.findGameMetrics(sceneSlug),
                shootoutMapper.findBatteryLab(batteryType),
                shootoutMapper.findCameraLab()
        );
    }
}
