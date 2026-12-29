package com.example.backend;

import com.example.backend.exception.BusinessException;
import com.example.backend.vo.BenchmarkCurve;
import com.example.backend.vo.BenchmarkCurve.Point;
import com.example.backend.vo.BenchmarkCurve.Series;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class BenchmarkCurveTest {
    private static final String SPEC = "mobile-soc-spec26";
    private static final String GB = "mobile-soc-efficiency-gb7";
    private static final String GPU = "mobile-soc-efficiency-snl";
    private static final String CHARGE = "charge-curves";

    private Point p(String x, String y) {
        return new Point(new BigDecimal(x), new BigDecimal(y));
    }

    private BenchmarkCurve curve(String chart, String suite, String method, Point... points) {
        return new BenchmarkCurve(new Series(1, chart, "v1", suite, "core", "super", method,
                CHARGE.equals(chart) ? "min" : "W", CHARGE.equals(chart) ? "Wh" : "分", false), List.of(points));
    }

    @Test
    void a20ScatterOnlySupportsObservedPoints() {
        BenchmarkCurve a = curve(SPEC, "INT", "scatter_svg", p("1.809985", "4.369992"), p("8.479984", "9.38999"));
        assertFalse(a.read(new BigDecimal("1.81")).orElseThrow().interpolated());
        assertTrue(a.read(new BigDecimal("1.811")).isEmpty());
        assertTrue(a.read(new BigDecimal("5")).isEmpty());
        assertTrue(a.compareAt(a, new BigDecimal("5")).isEmpty());
        assertTrue(a.read(new BigDecimal("9")).isEmpty());
    }

    @Test
    void estimateOnlyWithinCommonRange() {
        BenchmarkCurve a = curve(SPEC, "INT", "fitted_svg", p("1","2"),p("3","5"));
        BenchmarkCurve b = curve(SPEC, "INT", "fitted_svg", p("2","3"),p("4","4"));
        assertTrue(a.compareAt(b, BigDecimal.ONE).isEmpty());
        var result = a.compareAt(b, BigDecimal.valueOf(2)).orElseThrow();
        assertTrue(result.first().interpolated());
        assertFalse(result.second().interpolated());
        assertEquals(0, result.first().value().compareTo(new BigDecimal("3.5")));
        assertTrue(a.read(BigDecimal.TEN).isEmpty());
        assertThrows(BusinessException.class, () -> a.read(BigDecimal.ONE.negate()));
    }

    @Test
    void rejectDifferentMethodsOfTestingAndBlockedVersions() {
        BenchmarkCurve a = curve(SPEC, "INT", "fitted_svg", p("1","2"),p("3","5"));
        for (Series b : List.of(
                new Series(2,SPEC,"v1","FP","B","super","fitted_svg","W","分",false),
                new Series(2,SPEC,"v1","INT","B","medium","fitted_svg","W","分",false),
                new Series(2,SPEC,"v2","INT","B","super","fitted_svg","W","分",false),
                new Series(2,SPEC,"v1","INT","B","super","fitted_svg","W","分",true))) {
            assertThrows(BusinessException.class, () -> a.compareAt(new BenchmarkCurve(b,a.points()), BigDecimal.ONE));
        }
        var gb6 = curve(GB, "GB6", "fitted_svg", p("1","2"),p("3","5"));
        var gb7 = curve(GB, "GB7", "fitted_svg", p("1","2"),p("3","5"));
        assertThrows(BusinessException.class, () -> gb6.compareAt(gb7, BigDecimal.ONE));
        assertEquals(BigDecimal.valueOf(6),gb6.recommendedWatts().orElseThrow().high());
        assertTrue(a.recommendedWatts().isEmpty());
    }

    @Test
    void cleanChargingCopyOnly() {
        Point dip = p("2","4.99932");
        var charging = curve(CHARGE, null, "line_svg", p("1","5"),p("1.0","5.00"),dip);
        assertEquals(2,charging.points().size());
        assertEquals(p("2","5"),charging.points().get(1));
        assertEquals(new BigDecimal("4.99932"),dip.y());
        var gpu = curve(GPU, null, "line_svg", p("1","5"),dip);
        assertEquals(dip,gpu.points().get(1));
        assertEquals(new BigDecimal("0.5"),gpu.recommendedWatts().orElseThrow().low());
    }

    @Test
    void rejectInvalidInputWithoutSortingOrFilling() {
        for (Point bad : List.of(p("0","5"),p("1","6"),p("2","4.99"),p("2","-1"))) {
            assertThrows(BusinessException.class, () -> curve(CHARGE, null, "line_svg",p("1","5"),bad));
        }
        assertThrows(BusinessException.class, () -> curve(CHARGE,null,"line_svg"));
    }

    @Test
    void solveXHandlesMultiSolutionAndScatterProtection() {
        // 显卡曲线先升后降：目标性能 4.0 应返回两个功耗解（2.0W 与 4.0W）
        var dipCurve = curve("laptop-gpu-efficiency", null, "line_svg", p("1", "2"), p("3", "6"), p("5", "2"));
        var hits = dipCurve.solveX(new BigDecimal("4"));
        assertEquals(2, hits.size());
        assertEquals(0, hits.get(0).value().compareTo(new BigDecimal("2")));
        assertEquals(0, hits.get(1).value().compareTo(new BigDecimal("4")));
        assertTrue(hits.get(0).interpolated());

        // 离散实测点禁止插值：仅精确命中实测值，未命中返回空
        var scatter = curve(SPEC, "INT", "scatter_svg", p("1.81", "4.37"), p("8.48", "9.39"));
        assertTrue(scatter.solveX(new BigDecimal("6.5")).isEmpty());
        assertEquals(1, scatter.solveX(new BigDecimal("4.37")).size());
        assertFalse(scatter.solveX(new BigDecimal("4.37")).get(0).interpolated());
    }
}
