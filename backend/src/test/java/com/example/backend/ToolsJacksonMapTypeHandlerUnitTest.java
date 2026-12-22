package com.example.backend;

import com.example.backend.config.ToolsJacksonMapTypeHandler;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.sql.CallableStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@ExtendWith(OutputCaptureExtension.class)
class ToolsJacksonMapTypeHandlerUnitTest {

    private final ToolsJacksonMapTypeHandler handler = new ToolsJacksonMapTypeHandler();

    @Test
    void keepsSpecOrderAndValues() throws SQLException {
        ResultSet result = mock(ResultSet.class);
        when(result.getString(1)).thenReturn("{\"屏幕\":\"OLED\",\"内存\":\"16GB\"}");

        Map<String, String> specs = handler.getNullableResult(result, 1);
        assertEquals(List.of("屏幕", "内存"), List.copyOf(specs.keySet()));
        assertEquals("16GB", specs.get("内存"));
    }

    @Test
    void emptySpecsNeedNoWarning(CapturedOutput output) throws SQLException {
        CallableStatement statement = mock(CallableStatement.class);
        when(statement.getString(1)).thenReturn(null, " ", "null");
        for (int i = 0; i < 3; i++) {
            assertTrue(handler.getNullableResult(statement, 1).isEmpty());
        }
        assertFalse(output.getAll().contains("设备规格 JSON 解析失败"));
    }

    @Test
    void malformedSpecsWarnWithoutExposingContent(CapturedOutput output) throws SQLException {
        ResultSet result = mock(ResultSet.class);
        when(result.getString("specs")).thenReturn("{\"secret-field\":privateValue}");

        assertTrue(handler.getNullableResult(result, "specs").isEmpty());
        assertTrue(output.getAll().contains("设备规格 JSON 解析失败，列=specs"));
        assertFalse(output.getAll().contains("secret-field"));
        assertFalse(output.getAll().contains("privateValue"));
    }
}
