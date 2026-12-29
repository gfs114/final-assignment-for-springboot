package com.example.backend;

import com.example.backend.mapper.BenchmarkMapper;
import com.example.backend.service.impl.BenchmarkServiceImpl;
import com.example.backend.vo.BenchmarkResultVO;
import org.apache.ibatis.datasource.unpooled.UnpooledDataSource;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.SqlSessionFactoryBuilder;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.math.BigDecimal;
import java.util.ArrayList;

import static org.junit.jupiter.api.Assertions.*;

/** 仅显式指定快照库时运行。只注册测试数据 Mapper，不启动应用、Redis 或其他集成测试。 */
@EnabledIfEnvironmentVariable(named = "BENCHMARK_VERIFY_SCHEMA", matches = "[a-zA-Z0-9_]+")
class BenchmarkSnapshotTest {

    @Test
    void verifyImportedSnapshot() throws Exception {
        String url = "jdbc:mysql://127.0.0.1:3306/" + System.getenv("BENCHMARK_VERIFY_SCHEMA")
                + "?characterEncoding=utf8&serverTimezone=Asia/Shanghai";
        var dataSource = new UnpooledDataSource("com.mysql.cj.jdbc.Driver", url,
                System.getenv().getOrDefault("DB_USERNAME", "root"), System.getenv("DB_PASSWORD"));
        var config = new Configuration(new Environment("snapshot", new JdbcTransactionFactory(), dataSource));
        config.setMapUnderscoreToCamelCase(true);
        config.addMapper(BenchmarkMapper.class);
        try (var session = new SqlSessionFactoryBuilder().build(config).openSession();
             var statement = session.getConnection().createStatement()) {
            statement.execute("START TRANSACTION READ ONLY");
            var service = new BenchmarkServiceImpl(session.getMapper(BenchmarkMapper.class));
            var ids = new ArrayList<Integer>();
            try (var rows = statement.executeQuery("SELECT series_id FROM benchmark_series WHERE curve_method IS NOT NULL")) {
                while (rows.next()) {
                    ids.add(rows.getInt(1));
                }
            }
            assertEquals(311, ids.size());
            int points = 0;
            for (int id : ids) {
                var curve = service.curve(id);
                points += curve.points().size();
                assertEquals(id, curve.series().id());
                session.clearCache();
            }
            assertEquals(91309 - 5, points);
            var apple = service.curve(16202);
            assertTrue(apple.read(new BigDecimal("5")).isEmpty());
            assertTrue(apple.read(new BigDecimal("1.81")).isPresent());
            assertTrue(service.curve(16226).series().blocked());
            assertEquals(0, service.curve(16147).read(new BigDecimal("4.74")).orElseThrow().value()
                    .setScale(2, java.math.RoundingMode.HALF_UP).compareTo(new BigDecimal("5.80")));

            try (var row = statement.executeQuery("SELECT id FROM devices WHERE slug='apple-iphone-17-pro-max' AND deleted=0")) {
                assertTrue(row.next());
                var results = service.forDevice(row.getLong(1));
                assertTrue(results.stream().anyMatch(r -> !r.reference() && r.seriesId()==14327 && r.score().intValue()==534));
                assertTrue(results.stream().anyMatch(r -> !r.reference() && r.seriesId()==15070));
                assertTrue(results.stream().anyMatch(r -> r.reference() && r.chart().equals("chip-overall")
                        && r.blocked() && r.flags().contains("WEIGHT_MISMATCH") && !r.canCompareScoreWith(r)));
                var gb6 = results.stream().filter(r -> r.seriesId()==11940 && r.reference()).toList();
                assertEquals(2, gb6.size());
                assertFalse(gb6.get(0).canCompareScoreWith(gb6.get(1)));
                assertTrue(gb6.stream().noneMatch(BenchmarkResultVO::blocked));
            }
            assertTrue(service.forDevice(-1).isEmpty());
        }
    }
}
