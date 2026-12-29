package com.example.backend.mapper;

import com.example.backend.vo.BenchmarkViewVOs;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 2026 手机大横评只读数据 Mapper（游戏/操控延迟、电芯锁容/快充均功、影像实验室），与 benchmark_* 表解耦。
 */
@Mapper
public interface ShootoutMapper {

    @Select("""
            SELECT g.id, g.scene_slug, g.scene_name, g.model_name, g.device_id,
                   d.slug AS device_slug, d.image AS device_image, g.chip_name, g.resolution,
                   g.avg_fps, g.low_1_fps, g.power_w, g.max_temp_c,
                   g.metric_primary, g.metric_secondary, g.sample_rate_hz,
                   g.disputed, g.dispute_reason, g.note, g.sort_order
            FROM shootout_game_metrics g
            LEFT JOIN devices d ON d.id=g.device_id AND d.deleted=0
            WHERE (#{sceneSlug} IS NULL OR #{sceneSlug} = '' OR g.scene_slug=#{sceneSlug})
            ORDER BY g.scene_slug, g.sort_order, g.id
            """)
    List<BenchmarkViewVOs.ShootoutGame> findGameMetrics(@Param("sceneSlug") String sceneSlug);

    @Select("""
            SELECT g.id, g.scene_slug, g.scene_name, g.model_name, g.device_id,
                   d.slug AS device_slug, d.image AS device_image, g.chip_name, g.resolution,
                   g.avg_fps, g.low_1_fps, g.power_w, g.max_temp_c,
                   g.metric_primary, g.metric_secondary, g.sample_rate_hz,
                   g.disputed, g.dispute_reason, g.note, g.sort_order
            FROM shootout_game_metrics g
            LEFT JOIN devices d ON d.id=g.device_id AND d.deleted=0
            WHERE g.device_id=#{deviceId}
            ORDER BY FIELD(g.scene_slug,'endfield-1036p','wuthering-864p','hsr-981p','touch-latency','audio-latency','media-vs-retail-game'), g.sort_order
            """)
    List<BenchmarkViewVOs.ShootoutGame> findGameMetricsByDevice(@Param("deviceId") long deviceId);

    @Select("""
            SELECT b.id, b.table_type, b.model_name, b.device_id,
                   d.slug AS device_slug, d.image AS device_image, b.brand_group,
                   b.advertised_mah, b.rated_mah, b.measured_mah, b.reach_pct, b.lock_pct,
                   b.advertised_watt, b.avg_power_50_w, b.verdict, b.sort_order
            FROM shootout_battery_lab b
            LEFT JOIN devices d ON d.id=b.device_id AND d.deleted=0
            WHERE (#{tableType} IS NULL OR #{tableType} = '' OR b.table_type=#{tableType})
            ORDER BY b.table_type, b.sort_order, b.id
            """)
    List<BenchmarkViewVOs.ShootoutBattery> findBatteryLab(@Param("tableType") String tableType);

    @Select("""
            SELECT b.id, b.table_type, b.model_name, b.device_id,
                   d.slug AS device_slug, d.image AS device_image, b.brand_group,
                   b.advertised_mah, b.rated_mah, b.measured_mah, b.reach_pct, b.lock_pct,
                   b.advertised_watt, b.avg_power_50_w, b.verdict, b.sort_order
            FROM shootout_battery_lab b
            LEFT JOIN devices d ON d.id=b.device_id AND d.deleted=0
            WHERE b.device_id=#{deviceId}
            ORDER BY b.table_type, b.sort_order
            """)
    List<BenchmarkViewVOs.ShootoutBattery> findBatteryLabByDevice(@Param("deviceId") long deviceId);

    @Select("""
            SELECT c.id, c.subject_type, c.brand, c.model_name, c.device_id,
                   d.slug AS device_slug, d.image AS device_image, c.lens_role, c.focal_label,
                   c.sensor_info, c.raw_mtf50, c.raw_sharpened, c.readout_ms,
                   c.live_resolution, c.note, c.sort_order
            FROM shootout_camera_lab c
            LEFT JOIN devices d ON d.id=c.device_id AND d.deleted=0
            ORDER BY c.subject_type, c.sort_order, c.id
            """)
    List<BenchmarkViewVOs.ShootoutCamera> findCameraLab();

    @Select("""
            SELECT c.id, c.subject_type, c.brand, c.model_name, c.device_id,
                   d.slug AS device_slug, d.image AS device_image, c.lens_role, c.focal_label,
                   c.sensor_info, c.raw_mtf50, c.raw_sharpened, c.readout_ms,
                   c.live_resolution, c.note, c.sort_order
            FROM shootout_camera_lab c
            LEFT JOIN devices d ON d.id=c.device_id AND d.deleted=0
            WHERE c.device_id=#{deviceId}
            ORDER BY FIELD(c.lens_role,'ultrawide','main','tele1','tele2'), c.sort_order
            """)
    List<BenchmarkViewVOs.ShootoutCamera> findCameraLabByDevice(@Param("deviceId") long deviceId);
}
