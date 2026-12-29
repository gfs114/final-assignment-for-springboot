package com.example.backend.vo;

import com.example.backend.exception.BusinessException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** 原始点由数据库按 point_no 排序；计算只使用清洗后的副本，保留采样方式和测试版本。 */
public record BenchmarkCurve(Series series, List<Point> points) {

    public record Series(int id, String chart, String version, String suite, String coreName,
                         String coreGroup, String method, String xUnit, String yUnit, boolean blocked) {}
    public record Point(BigDecimal x, BigDecimal y) {}
    public record Range(BigDecimal low, BigDecimal high) {}
    public record Reading(BigDecimal value, boolean interpolated) {}
    public record Comparison(BigDecimal x, Reading first, Reading second) {}

    private static final BigDecimal ENERGY_ROUNDING = new BigDecimal("0.001");

    public BenchmarkCurve {
        if (series.method() == null || points.isEmpty()) {
            throw new BusinessException("缺少曲线数据");
        }
        boolean charging = "charge-curves".equals(series.chart());
        List<Point> clean = new ArrayList<>(points.size());
        for (Point point : points) {
            if (point.x().signum() < 0 || point.y().signum() < 0) {
                throw new BusinessException("曲线坐标异常");
            }
            if (!clean.isEmpty()) {
                Point last = clean.get(clean.size() - 1);
                int order = point.x().compareTo(last.x());
                if (order == 0 && point.y().compareTo(last.y()) == 0) {
                    continue;
                }
                if (order <= 0) {
                    throw new BusinessException("横坐标逆序或同一位置出现不同数值");
                }
                // 累计输入能量只修正微小的绘图舍入误差，显卡分数等真实波动不能抹平。
                if (charging && point.y().compareTo(last.y()) < 0) {
                    if (last.y().subtract(point.y()).compareTo(ENERGY_ROUNDING) > 0) {
                        throw new BusinessException("充电能量回落超过允许误差");
                    }
                    point = new Point(point.x(), last.y());
                }
            }
            clean.add(point);
        }
        points = List.copyOf(clean);
    }

    /** 参考区间只作展示，实际可读范围取决于该型号覆盖的数据。 */
    public Optional<Range> recommendedWatts() {
        return switch (series.chart()) {
            case "mobile-soc-efficiency-gb7" -> Optional.of(new Range(BigDecimal.valueOf(2), BigDecimal.valueOf(6)));
            case "mobile-soc-efficiency-snl" -> Optional.of(new Range(new BigDecimal("0.5"), BigDecimal.valueOf(2)));
            default -> Optional.empty();
        };
    }

    /** 横轴以原图单位传入。散点只支持读取已有位置，折线和拟合线在相邻图点间做线性估算。 */
    public Optional<Reading> read(BigDecimal x) {
        if (x == null || x.signum() < 0) {
            throw new BusinessException("横坐标必须是非负数");
        }
        Point left = null;
        for (Point right : points) {
            int order = x.compareTo(right.x());
            // SVG 反算可能把 1.81 W 表示为 1.809985 W。仅对输入到百分位的瓦数吸附微小误差。
            if (order == 0 || ("W".equals(series.xUnit()) && x.stripTrailingZeros().scale() <= 2
                    && x.subtract(right.x()).abs().compareTo(new BigDecimal("0.0005")) <= 0)) {
                return Optional.of(new Reading(right.y(), false));
            }
            if (order < 0) {
                if (left == null || !("fitted_svg".equals(series.method()) || "line_svg".equals(series.method()))) {
                    return Optional.empty();
                }
                BigDecimal delta = right.y().subtract(left.y()).multiply(x.subtract(left.x()))
                        .divide(right.x().subtract(left.x()), 6, RoundingMode.HALF_UP);
                return Optional.of(new Reading(left.y().add(delta), true));
            }
            left = right;
        }
        return Optional.empty();
    }

    /** 仅同项目、同版本、同套件和同核心组可以自动横评。缺点位时不补零、不外推。 */
    public Optional<Comparison> compareAt(BenchmarkCurve other, BigDecimal x) {
        Series b = other.series();
        if (series.blocked() || b.blocked() || !series.chart().equals(b.chart())
                || !series.version().equals(b.version()) || !Objects.equals(series.suite(), b.suite())
                || !Objects.equals(series.coreGroup(), b.coreGroup())
                || !Objects.equals(series.xUnit(), b.xUnit()) || !Objects.equals(series.yUnit(), b.yUnit())) {
            throw new BusinessException("测试口径不同或存在待复核标记，不能自动对比");
        }
        return read(x).flatMap(first -> other.read(x).map(second -> new Comparison(x, first, second)));
    }

    /**
     * 同性能反向求值：给定纵轴目标性能分 y，返回曲线覆盖区间内所有交点对应的横坐标（功耗或时间）。
     * 散点仅允许命中已有实测点；折线/拟合线扫描全部分段，完整保留因显卡或芯片性能回落产生的多解。
     */
    public List<Reading> solveX(BigDecimal targetY) {
        if (targetY == null || targetY.signum() < 0) {
            throw new BusinessException("目标性能值必须是非负数");
        }
        boolean canInterpolate = "fitted_svg".equals(series.method()) || "line_svg".equals(series.method());
        BigDecimal tolerance = new BigDecimal("0.005");
        List<Reading> hits = new ArrayList<>();
        Point left = null;
        for (Point right : points) {
            if (right.y().subtract(targetY).abs().compareTo(tolerance) <= 0) {
                addDistinctReading(hits, new Reading(right.x(), false));
            } else if (canInterpolate && left != null) {
                int cmpL = left.y().compareTo(targetY);
                int cmpR = right.y().compareTo(targetY);
                if ((cmpL < 0 && cmpR > 0) || (cmpL > 0 && cmpR < 0)) {
                    BigDecimal dy = right.y().subtract(left.y());
                    BigDecimal ratio = targetY.subtract(left.y()).divide(dy, 8, RoundingMode.HALF_UP);
                    BigDecimal estX = left.x().add(right.x().subtract(left.x()).multiply(ratio))
                            .setScale(4, RoundingMode.HALF_UP);
                    addDistinctReading(hits, new Reading(estX, true));
                }
            }
            left = right;
        }
        return List.copyOf(hits);
    }

    private static void addDistinctReading(List<Reading> list, Reading candidate) {
        BigDecimal dedup = new BigDecimal("0.002");
        for (Reading existing : list) {
            if (existing.value().subtract(candidate.value()).abs().compareTo(dedup) <= 0) {
                return;
            }
        }
        list.add(candidate);
    }
}
