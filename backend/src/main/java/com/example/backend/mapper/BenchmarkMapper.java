package com.example.backend.mapper;

import com.example.backend.vo.BenchmarkCurve;
import com.example.backend.vo.BenchmarkResultVO;
import com.example.backend.vo.BenchmarkViewVOs;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/** 测试数据均为只读。表中保留的原始榜单、审核状态和曲线点不参与设备编辑。 */
@Mapper
public interface BenchmarkMapper {

    // 禁用或修改过的设备在重新匹配前不沿用旧关系。具体子版本只在芯片档案自身展示。
    @Select("""
            SELECT s.series_id, d.id AS subject_id, t.id <> d.id AS is_reference, s.model_name,
                   s.chart_slug, c.data_version, s.suite, s.core_name, s.curve_method, l.match_status,
                   r.metric, r.score, r.unit, r.rank_no,
                   (SELECT GROUP_CONCAT(q.flag ORDER BY q.flag) FROM benchmark_quality_flags q
                    WHERE q.series_id=s.series_id) AS flags,
                   EXISTS(SELECT 1 FROM benchmark_quality_flags q
                          WHERE q.series_id=s.series_id AND q.blocks_comparison) AS blocked
            FROM devices t
            LEFT JOIN benchmark_chip_refs ref ON ref.device_id=t.id AND ref.device_version=t.edit_version
            JOIN benchmark_links l ON l.device_id=t.id OR (l.device_id=ref.chip_id
                  AND l.match_status='matched' AND l.device_version=ref.chip_version)
            JOIN devices d ON d.id=l.device_id AND d.deleted=0 AND d.edit_version=l.device_version
            JOIN benchmark_series s ON s.series_id=l.series_id
            JOIN benchmark_charts c ON c.slug=s.chart_slug
            LEFT JOIN benchmark_rankings r ON r.series_id=s.series_id
            WHERE t.id=#{id} AND t.deleted=0 AND l.match_status IN ('matched','variant')
            ORDER BY is_reference,s.series_id,r.metric
            """)
    List<BenchmarkResultVO> findByDevice(@Param("id") long id);

    @Select("""
            SELECT s.series_id,s.chart_slug,c.data_version,s.suite,s.core_name,s.core_group,
                   s.curve_method,c.x_unit,c.y_unit,
                   EXISTS(SELECT 1 FROM benchmark_quality_flags q
                          WHERE q.series_id=s.series_id AND q.blocks_comparison) AS blocked
            FROM benchmark_series s JOIN benchmark_charts c ON c.slug=s.chart_slug
            WHERE s.series_id=#{id} AND s.curve_method IS NOT NULL
            """)
    BenchmarkCurve.Series findSeries(@Param("id") int id);

    @Select("""
            SELECT x_value,y_value FROM benchmark_curve_points
            WHERE series_id=#{id} ORDER BY point_no
            """)
    List<BenchmarkCurve.Point> findPoints(@Param("id") int id);

    @Select("""
            SELECT slug, category_key, category_name, title, title_en, chart_type, description,
                   x_label, x_unit, y_label, y_unit, data_version, source_url,
                   CAST(config AS CHAR) AS config
            FROM benchmark_charts
            ORDER BY FIELD(slug,
                'mobile-soc-spec26','mobile-soc-efficiency-gb7','mobile-soc-efficiency-snl','laptop-gpu-efficiency','charge-curves',
                'chip-overall','chip-cpu','chip-gpu','chip-cpu-efficiency',
                'geekbench-6','geekbench-5','gfxbench-5','3dmark-wle','battery-life-5-0'), slug
            """)
    List<BenchmarkViewVOs.ChartMeta> listCharts();

    @Select("""
            SELECT s.series_id, d.id AS device_id, d.slug AS device_slug, d.name AS device_name,
                   d.image AS device_image, s.brand_group, s.model_name, s.chart_slug, s.suite,
                   s.core_name, r.metric, r.metric_name, r.rank_no, r.score, r.unit, r.display_value,
                   l.match_status,
                   (SELECT GROUP_CONCAT(q.flag ORDER BY q.flag) FROM benchmark_quality_flags q
                    WHERE q.series_id=s.series_id) AS flags,
                   EXISTS(SELECT 1 FROM benchmark_quality_flags q
                          WHERE q.series_id=s.series_id AND q.blocks_comparison) AS blocked
            FROM benchmark_series s
            JOIN benchmark_rankings r ON r.series_id=s.series_id
            LEFT JOIN benchmark_links l ON l.series_id=s.series_id
            LEFT JOIN devices d ON d.id=l.device_id AND d.deleted=0 AND d.edit_version=l.device_version
            WHERE s.chart_slug=#{chartSlug}
              AND (#{metric} IS NULL OR #{metric} = '' OR r.metric=#{metric})
            ORDER BY r.metric, r.rank_no, s.series_id
            """)
    List<BenchmarkViewVOs.RankingRow> findRankingsByChart(@Param("chartSlug") String chartSlug,
                                                          @Param("metric") String metric);

    @Select("""
            SELECT s.series_id, d.id AS device_id, d.slug AS device_slug, d.name AS device_name,
                   s.brand_group, s.model_name, s.chart_slug, s.suite, s.core_name, s.core_group,
                   s.curve_method, l.match_status,
                   (SELECT GROUP_CONCAT(q.flag ORDER BY q.flag) FROM benchmark_quality_flags q
                    WHERE q.series_id=s.series_id) AS flags,
                   EXISTS(SELECT 1 FROM benchmark_quality_flags q
                          WHERE q.series_id=s.series_id AND q.blocks_comparison) AS blocked,
                   CAST(s.metadata AS CHAR) AS metadata
            FROM benchmark_series s
            LEFT JOIN benchmark_links l ON l.series_id=s.series_id
            LEFT JOIN devices d ON d.id=l.device_id AND d.deleted=0 AND d.edit_version=l.device_version
            WHERE s.chart_slug=#{chartSlug} AND s.curve_method IS NOT NULL
            ORDER BY s.series_id
            """)
    List<BenchmarkViewVOs.SeriesOption> findCurveSeriesByChart(@Param("chartSlug") String chartSlug);

    @Select("""
            SELECT s.series_id, s.model_name, s.brand_group, d.id AS device_id, d.slug AS device_slug,
                   (SELECT GROUP_CONCAT(q.flag ORDER BY q.flag) FROM benchmark_quality_flags q
                    WHERE q.series_id=s.series_id) AS flags
            FROM benchmark_series s
            LEFT JOIN benchmark_links l ON l.series_id=s.series_id
            LEFT JOIN devices d ON d.id=l.device_id AND d.deleted=0 AND d.edit_version=l.device_version
            WHERE s.series_id=#{id}
            """)
    BenchmarkViewVOs.SeriesDetail findSeriesDetail(@Param("id") int id);
}
