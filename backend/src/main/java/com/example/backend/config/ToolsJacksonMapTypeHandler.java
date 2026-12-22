package com.example.backend.config;

import lombok.extern.slf4j.Slf4j;
import org.apache.ibatis.type.BaseTypeHandler;
import org.apache.ibatis.type.JdbcType;
import org.apache.ibatis.type.MappedTypes;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.sql.CallableStatement;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;

/** 使用 Jackson 3 在设备规格的 JSON 列与 Java Map 之间转换，按读取顺序保留参数。 */
@Slf4j
@MappedTypes(Map.class)
public class ToolsJacksonMapTypeHandler extends BaseTypeHandler<Map<String, String>> {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final TypeReference<LinkedHashMap<String, String>> MAP_TYPE = new TypeReference<>() {
    };

    @Override
    public void setNonNullParameter(PreparedStatement ps, int i, Map<String, String> parameter, JdbcType jdbcType) throws SQLException {
        try {
            ps.setString(i, OBJECT_MAPPER.writeValueAsString(parameter));
        } catch (JacksonException ex) {
            throw new SQLException("JSON 序列化失败", ex);
        }
    }

    @Override
    public Map<String, String> getNullableResult(ResultSet rs, String columnName) throws SQLException {
        return parseJson(rs.getString(columnName), columnName);
    }

    @Override
    public Map<String, String> getNullableResult(ResultSet rs, int columnIndex) throws SQLException {
        return parseJson(rs.getString(columnIndex), String.valueOf(columnIndex));
    }

    @Override
    public Map<String, String> getNullableResult(CallableStatement cs, int columnIndex) throws SQLException {
        return parseJson(cs.getString(columnIndex), String.valueOf(columnIndex));
    }

    /** 空值或无法解析的规格按空集合展示，写入时的序列化错误则交给数据库访问层处理。 */
    private Map<String, String> parseJson(String raw, String column) {
        if (raw == null || raw.isBlank()) {
            return new LinkedHashMap<>();
        }
        try {
            Map<String, String> map = OBJECT_MAPPER.readValue(raw, MAP_TYPE);
            return map != null ? map : new LinkedHashMap<>();
        } catch (JacksonException ex) {
            // 解析异常可能包含原文，只记录定位问题所需的信息。
            log.warn("设备规格 JSON 解析失败，列={}，字符数={}，异常类型={}，按空规格返回",
                    column, raw.length(), ex.getClass().getSimpleName());
            return new LinkedHashMap<>();
        }
    }

}
