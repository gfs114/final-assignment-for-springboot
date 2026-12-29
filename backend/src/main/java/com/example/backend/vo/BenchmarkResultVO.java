package com.example.backend.vo;

import java.math.BigDecimal;
import java.util.Objects;

/** 每个榜单指标单独一行，曲线只返回索引。reference 为真时表示芯片参考，不能作为整机实测。 */
public record BenchmarkResultVO(int seriesId, long subjectId, boolean reference, String model,
                                String chart, String version, String suite, String coreName,
                                String method, String matchStatus, String metric, BigDecimal score,
                                String unit, Integer rankNo, String flags, boolean blocked) {

    /** 排行缺项、不同分辨率或不同测试版本均不可直接计算差值，曲线另走 compareAt。 */
    public boolean canCompareScoreWith(BenchmarkResultVO other) {
        return other != null && !blocked && !other.blocked && score != null && other.score != null
                && metric != null && metric.equals(other.metric) && chart.equals(other.chart)
                && version.equals(other.version) && Objects.equals(unit, other.unit)
                && Objects.equals(suite, other.suite) && Objects.equals(coreName, other.coreName);
    }
}
