package com.example.backend;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.example.backend.dto.CompareVerdictRequestDTO;
import com.example.backend.dto.UpgradeCheckRequestDTO;
import com.example.backend.entity.Device;
import com.example.backend.exception.BusinessException;
import com.example.backend.mapper.DeviceMapper;
import com.example.backend.service.AiKnowledgeService;
import com.example.backend.service.AiProviderService;
import com.example.backend.service.DeviceService;
import com.example.backend.service.ai.AiRateLimiter;
import com.example.backend.service.impl.ChipGraphServiceImpl;
import com.example.backend.service.impl.DeviceDecisionServiceImpl;
import com.example.backend.util.ChipSpecMatcher;
import com.example.backend.util.DeviceMetricParser;
import com.example.backend.util.RedisUtils;
import com.example.backend.vo.ChipGraphVO;
import com.example.backend.vo.CompareRuleVerdictVO;
import com.example.backend.vo.DeviceBriefVO;
import com.example.backend.vo.DeviceDetailVO;
import com.example.backend.vo.UpgradeCheckVO;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * 覆盖芯片图谱聚合、跨品牌度量衡解析、对比场景规则预评与跨代换机体检核心逻辑的纯单元测试。
 */
class ChipGraphAndDecisionTest {

    @BeforeAll
    static void initMybatisPlusLambdaCache() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), Device.class);
    }

    @Test
    void chipSpecMatcherExtractsProcessFreqAndDisambiguatesNames() {
        Map<String, String> specs = Map.of(
                "CPU", "8 核 Oryon（最高 4.80GHz）",
                "制程", "台积电 2nm (N2)"
        );
        assertEquals(2.0, ChipSpecMatcher.extractProcessNm(specs));
        assertEquals("2nm", ChipSpecMatcher.formatProcessNode(2.0));
        assertEquals("4.80GHz", ChipSpecMatcher.extractMaxFreqText(specs));
        assertEquals("2026", ChipSpecMatcher.extractReleaseYear("2026-09"));

        Device a18 = new Device();
        a18.setId(1L);
        a18.setBrand("Apple");
        a18.setName("Apple A18");
        Device a18Pro = new Device();
        a18Pro.setId(2L);
        a18Pro.setBrand("Apple");
        a18Pro.setName("Apple A18 Pro");

        String text = ChipSpecMatcher.extractChipSpecText(Map.of("处理器", "Apple A18 Pro 芯片"));
        List<Device> matched = ChipSpecMatcher.matchChipsInSpecText(text, List.of(a18, a18Pro));
        assertEquals(1, matched.size());
        assertEquals(2L, matched.get(0).getId());
    }

    @Test
    void chipGraphBuildsBrandLanesLinkedDevicesAndPeerChips() {
        DeviceMapper mapper = mock(DeviceMapper.class);
        RedisUtils redisUtils = mock(RedisUtils.class);
        when(redisUtils.get(anyString())).thenReturn(null);

        Device chip1 = new Device();
        chip1.setId(101L);
        chip1.setSlug("snapdragon-8-elite-gen-6");
        chip1.setCategory("mobile-socs");
        chip1.setBrand("高通");
        chip1.setName("高通 骁龙 8 Elite Gen 6");
        chip1.setReleased("2026-09");
        chip1.setSpecs(Map.of("CPU", "8 核（最高 4.80GHz）", "制程", "台积电 2nm"));

        Device chip2 = new Device();
        chip2.setId(102L);
        chip2.setSlug("dimensity-9600-pro");
        chip2.setCategory("mobile-socs");
        chip2.setBrand("联发科");
        chip2.setName("联发科 天玑 9600 Pro");
        chip2.setReleased("2026-09");
        chip2.setSpecs(Map.of("CPU", "8 核（最高 4.55GHz）", "制程", "台积电 2nm"));

        Device phone = new Device();
        phone.setId(201L);
        phone.setSlug("xiaomi-17-pro");
        phone.setCategory("phones");
        phone.setBrand("小米");
        phone.setName("小米 17 Pro");
        phone.setReleased("2026-10");
        phone.setPrice("¥4999 起");
        phone.setPriceValue(BigDecimal.valueOf(4999));
        phone.setSpecs(Map.of("处理器", "高通 骁龙 8 Elite Gen 6"));

        when(mapper.selectList(any())).thenReturn(List.of(chip1, chip2), List.of(phone));

        ChipGraphServiceImpl service = new ChipGraphServiceImpl(mapper, redisUtils);
        ChipGraphVO graph = service.getChipGraph("mobile-socs");

        assertEquals("mobile-socs", graph.getCategory());
        assertEquals(2, graph.getTotalChips());
        assertEquals(1, graph.getTotalLinkedDevices());
        assertEquals(2, graph.getLanes().size());
        assertEquals("高通", graph.getLanes().get(0).getBrand());
        assertEquals(1, graph.getLanes().get(0).getChips().get(0).getLinkedDeviceCount());
        assertEquals("¥4999", graph.getLanes().get(0).getChips().get(0).getPriceRangeText());
        assertEquals(1, graph.getLanes().get(0).getChips().get(0).getPeerChips().size());
        assertEquals("dimensity-9600-pro", graph.getLanes().get(0).getChips().get(0).getPeerChips().get(0).getSlug());
        verify(redisUtils).set(anyString(), any(ChipGraphVO.class), anyLong(), any());
    }

    @Test
    void compareRuleAndUpgradeCheckEvaluateRealDeltasAndChipJump() {
        DeviceService deviceService = mock(DeviceService.class);
        DeviceMapper deviceMapper = mock(DeviceMapper.class);
        AiProviderService providerService = mock(AiProviderService.class);
        AiKnowledgeService knowledgeService = mock(AiKnowledgeService.class);
        AiRateLimiter rateLimiter = mock(AiRateLimiter.class);

        DeviceDetailVO oldPhone = buildPhone(1L, "mi-12", "小米 12", "2022-01", "¥3699 起", 3699,
                "4500mAh / 67W有线", "180g / 8.16mm", "12GB / 256GB", "6.28 英寸 120Hz", 10L, "sd-8-gen1", "高通 骁龙 8 Gen 1");
        DeviceDetailVO newPhone = buildPhone(2L, "mi-17", "小米 17", "2026-09", "¥4499 起", 4499,
                "6500mAh / 120W有线", "174g / 7.9mm", "16GB / 1TB", "6.36 英寸 120Hz", 11L, "sd-8-elite-6", "高通 骁龙 8 Elite Gen 6");

        Device oldChip = new Device();
        oldChip.setId(10L);
        oldChip.setSlug("sd-8-gen1");
        oldChip.setCategory("mobile-socs");
        oldChip.setName("高通 骁龙 8 Gen 1");
        oldChip.setSpecs(Map.of("制程", "4nm", "CPU", "8 核 3.00GHz"));

        Device newChip = new Device();
        newChip.setId(11L);
        newChip.setSlug("sd-8-elite-6");
        newChip.setCategory("mobile-socs");
        newChip.setName("高通 骁龙 8 Elite Gen 6");
        newChip.setSpecs(Map.of("制程", "2nm", "CPU", "8 核 4.80GHz"));

        when(deviceService.getDetailById(1L)).thenReturn(oldPhone);
        when(deviceService.getDetailById(2L)).thenReturn(newPhone);
        when(deviceMapper.selectById(10L)).thenReturn(oldChip);
        when(deviceMapper.selectById(11L)).thenReturn(newChip);

        DeviceDecisionServiceImpl service = new DeviceDecisionServiceImpl(
                deviceService, deviceMapper, providerService, knowledgeService, rateLimiter,
                Executors.newSingleThreadExecutor(), Executors.newSingleThreadExecutor()
        );

        CompareVerdictRequestDTO compareReq = new CompareVerdictRequestDTO();
        compareReq.setDeviceIds(List.of(1L, 2L));
        compareReq.setScenario("battery");
        CompareRuleVerdictVO rule = service.evaluateCompareRule(compareReq);
        assertEquals(2L, rule.getRecommendedDeviceId());
        assertFalse(rule.getDimensions().isEmpty());

        UpgradeCheckRequestDTO upgradeReq = new UpgradeCheckRequestDTO();
        upgradeReq.setFromDeviceId(1L);
        upgradeReq.setToDeviceId(2L);
        upgradeReq.setPainPoints(List.of("battery", "storage", "performance"));
        UpgradeCheckVO report = service.evaluateUpgrade(upgradeReq);

        assertEquals("RECOMMEND_NOW", report.getVerdictLevel());
        assertTrue(report.getUpgradeScore() >= 72);
        assertTrue(report.getChipComparison().isAvailable());
        assertEquals("4nm", report.getChipComparison().getFromChipProcess());
        assertEquals("2nm", report.getChipComparison().getToChipProcess());
        assertEquals(3, report.getPainPointFindings().size());
        assertTrue(report.getPainPointFindings().stream().allMatch(f -> "improved".equals(f.getStatus())));

        // 同机校验必须拒绝
        UpgradeCheckRequestDTO sameReq = new UpgradeCheckRequestDTO();
        sameReq.setFromDeviceId(1L);
        sameReq.setToDeviceId(1L);
        assertThrows(BusinessException.class, () -> service.evaluateUpgrade(sameReq));
    }

    @Test
    void metricParserNormalizesKgAndTbUnits() {
        DeviceDetailVO laptop = new DeviceDetailVO();
        laptop.setId(99L);
        laptop.setCategory("laptops");
        laptop.setReleased("2026-08");
        laptop.setSpecs(Map.of(
                "重量/电池", "1.42kg / 72Wh / 100W快充",
                "内存/存储", "32GB / 2TB SSD"
        ));
        DeviceMetricParser.DeviceMetrics m = DeviceMetricParser.extract(laptop);
        assertNotNull(m.weightGrams());
        assertEquals(1420.0, m.weightGrams().value(), 0.1);
        assertEquals("1.42kg", m.weightGrams().display());
        assertEquals(72.0, m.battery().value(), 0.1);
        assertEquals(2048.0, m.maxStorageGb().value(), 0.1);
        assertEquals("2TB", m.maxStorageGb().display());
    }

    private DeviceDetailVO buildPhone(
            Long id, String slug, String name, String released, String price, long priceVal,
            String battery, String weightAndThick, String ramRom, String screen,
            Long chipId, String chipSlug, String chipName) {
        DeviceDetailVO vo = new DeviceDetailVO();
        vo.setId(id);
        vo.setSlug(slug);
        vo.setCategory("phones");
        vo.setBrand("小米");
        vo.setName(name);
        vo.setReleased(released);
        vo.setPrice(price);
        vo.setPriceValue(BigDecimal.valueOf(priceVal));
        Map<String, String> specs = new LinkedHashMap<>();
        specs.put("电池容量", battery);
        specs.put("机身重量", weightAndThick);
        specs.put("机身厚度", weightAndThick);
        specs.put("内存/存储", ramRom);
        specs.put("屏幕", screen);
        vo.setSpecs(specs);
        DeviceBriefVO chip = new DeviceBriefVO();
        chip.setId(chipId);
        chip.setSlug(chipSlug);
        chip.setCategory("mobile-socs");
        chip.setName(chipName);
        vo.setRelatedChips(List.of(chip));
        return vo;
    }

}
