package com.example.backend.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.backend.entity.DeviceCorrection;
import com.example.backend.vo.CorrectionVO;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/** 审核日志只追加，用户进度、审核队列和审计页共用同一份字段变更记录。 */
@Mapper
public interface DeviceCorrectionMapper extends BaseMapper<DeviceCorrection> {

    @Select("""
            <script>
            SELECT c.id, c.device_id, c.device_name, c.field_key, c.old_value, c.new_value,
                   c.evidence, c.status, c.created_at, c.updated_at, a.reason
                   <if test="userId == null">, c.user_id, a.operator_id, a.id AS log_id</if>
              FROM device_corrections c
              LEFT JOIN admin_action_logs a ON a.target_type = 'DEVICE_CORRECTION' AND a.target_id = c.id
            <where>
                <if test="userId != null">AND c.user_id = #{userId}</if>
                <if test="status != null">AND c.status = #{status}</if>
                <if test="audit">AND a.id IS NOT NULL</if>
            </where>
            <choose>
                <when test="audit">ORDER BY a.id DESC</when>
                <otherwise>ORDER BY c.id DESC</otherwise>
            </choose>
            </script>
            """)
    Page<CorrectionVO> selectTickets(Page<CorrectionVO> page, @Param("userId") Long userId,
                                     @Param("status") String status, @Param("audit") boolean audit);

    @Insert("""
            INSERT INTO admin_action_logs (operator_id, target_type, target_id, action, reason)
            VALUES (#{operatorId}, 'DEVICE_CORRECTION', #{id}, #{action}, #{reason})
            """)
    int insertReviewLog(@Param("operatorId") Long operatorId, @Param("id") Long id,
                        @Param("action") String action, @Param("reason") String reason);
}
