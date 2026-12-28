package com.example.backend.service.impl;

import com.example.backend.common.SlugValidator;
import com.example.backend.dto.CompareVerdictRequestDTO;
import com.example.backend.dto.UpgradeCheckRequestDTO;
import com.example.backend.entity.Device;
import com.example.backend.exception.BusinessException;
import com.example.backend.mapper.DeviceMapper;
import com.example.backend.service.AiKnowledgeService;
import com.example.backend.service.AiProviderService;
import com.example.backend.service.DeviceDecisionService;
import com.example.backend.service.DeviceService;
import com.example.backend.service.ai.AiRateLimiter;
import com.example.backend.util.ChipSpecMatcher;
import com.example.backend.util.DeviceMetricParser;
import com.example.backend.util.DeviceMetricParser.DeviceMetrics;
import com.example.backend.util.DeviceMetricParser.MetricValue;
import com.example.backend.vo.CompareRuleVerdictVO;
import com.example.backend.vo.CompareRuleVerdictVO.DeviceScoreVO;
import com.example.backend.vo.CompareRuleVerdictVO.DimensionWinnerVO;
import com.example.backend.vo.DeviceBriefVO;
import com.example.backend.vo.DeviceDetailSpecsVO;
import com.example.backend.vo.DeviceDetailVO;
import com.example.backend.vo.DeviceSkuVO;
import com.example.backend.vo.DeviceSpecItemVO;
import com.example.backend.vo.DeviceSpecSectionVO;
import com.example.backend.vo.UpgradeCheckVO;
import com.example.backend.vo.UpgradeCheckVO.PainPointFindingVO;
import com.example.backend.vo.UpgradeCheckVO.UpgradeChipComparisonVO;
import com.example.backend.vo.UpgradeCheckVO.UpgradeMetricDeltaVO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 对比决策与换机体检服务实现：先以确定性规则引擎毫秒级输出量化结论，再按需叠加 RAG 与流式大模型点评；
 * 若当前未配置可用大模型则平滑降级为规则结论，确保前台交互永不白屏或中断。
 */
@Slf4j
@Service
public class DeviceDecisionServiceImpl implements DeviceDecisionService {

    private static final long SSE_TIMEOUT_MS = 95_000L;
    private static final long STREAM_BUDGET_MS = 85_000L;
    private static final long RAG_TIMEOUT_MS = 3_500L;

    private static final Map<String, String> SCENARIO_LABELS = Map.ofEntries(
            Map.entry("balanced", "日常综合均衡"),
            Map.entry("camera", "影像拍照创作"),
            Map.entry("gaming", "高帧性能游戏"),
            Map.entry("battery", "重度续航快充"),
            Map.entry("portable", "轻薄便携手感"),
            Map.entry("value", "预算高性价比"),
            Map.entry("office", "移动轻薄办公"),
            Map.entry("creative", "剪辑渲染创作"),
            Map.entry("anc", "通勤降噪体验"),
            Map.entry("hifi", "音质听感表现"),
            Map.entry("performance", "极致核心性能"),
            Map.entry("efficiency", "能效与温控表现")
    );

    private static final Map<String, String> PAIN_POINT_LABELS = Map.of(
            "battery", "续航焦虑",
            "charging", "充电太慢",
            "performance", "性能卡顿",
            "storage", "存储告急",
            "weight", "机身偏重",
            "camera", "影像落后",
            "screen", "屏幕观感一般",
            "anc", "降噪与连接体验"
    );

    private static final Set<String> CHIP_CATEGORIES = Set.of("mobile-socs", "cpus", "gpus");

    private final DeviceService deviceService;
    private final DeviceMapper deviceMapper;
    private final AiProviderService providerService;
    private final AiKnowledgeService knowledgeService;
    private final AiRateLimiter rateLimiter;
    private final Executor aiStreamExecutor;
    private final Executor aiRagExecutor;

    public DeviceDecisionServiceImpl(
            DeviceService deviceService,
            DeviceMapper deviceMapper,
            AiProviderService providerService,
            AiKnowledgeService knowledgeService,
            AiRateLimiter rateLimiter,
            @Qualifier("aiStreamExecutor") Executor aiStreamExecutor,
            @Qualifier("aiRagExecutor") Executor aiRagExecutor) {
        this.deviceService = deviceService;
        this.deviceMapper = deviceMapper;
        this.providerService = providerService;
        this.knowledgeService = knowledgeService;
        this.rateLimiter = rateLimiter;
        this.aiStreamExecutor = aiStreamExecutor;
        this.aiRagExecutor = aiRagExecutor;
    }

    @Override
    public CompareRuleVerdictVO evaluateCompareRule(CompareVerdictRequestDTO request) {
        List<DeviceDetailVO> devices = loadValidatedCompareDevices(request.getDeviceIds());
        String scenarioKey = normalizeScenario(request.getScenario());
        return computeCompareRule(devices, scenarioKey);
    }

    @Override
    public SseEmitter streamCompareVerdict(CompareVerdictRequestDTO request, String clientIp) {
        List<DeviceDetailVO> devices = loadValidatedCompareDevices(request.getDeviceIds());
        String scenarioKey = normalizeScenario(request.getScenario());
        CompareRuleVerdictVO ruleVerdict = computeCompareRule(devices, scenarioKey);
        rateLimiter.checkAndAcquire(resolveRateLimitKey(clientIp));

        String pinnedProvider = providerService.getActiveProvider();
        String customNeed = request.getCustomNeed() == null ? "" : request.getCustomNeed().trim();
        String ragQuery = devices.stream().map(DeviceDetailVO::getName).reduce((a, b) -> a + " " + b).orElse("")
                + " " + ruleVerdict.getScenarioLabel();
        String systemPrompt = buildCompareSystemPrompt();
        String userPrompt = buildCompareUserPrompt(devices, ruleVerdict, customNeed);

        return launchDecisionStream(
                "rule", ruleVerdict, pinnedProvider, ragQuery, systemPrompt, userPrompt
        );
    }

    @Override
    public UpgradeCheckVO evaluateUpgrade(UpgradeCheckRequestDTO request) {
        if (request.getFromDeviceId().equals(request.getToDeviceId())) {
            throw new BusinessException(400, "当前旧机与意向新机不能相同");
        }
        DeviceDetailVO fromDevice = deviceService.getDetailById(request.getFromDeviceId());
        DeviceDetailVO toDevice = deviceService.getDetailById(request.getToDeviceId());
        if (!fromDevice.getCategory().equals(toDevice.getCategory())) {
            throw new BusinessException(400, "换机体检仅支持同品类设备对比");
        }
        return computeUpgradeReport(fromDevice, toDevice, request.getPainPoints());
    }

    @Override
    public SseEmitter streamUpgradeVerdict(UpgradeCheckRequestDTO request, String clientIp) {
        if (request.getFromDeviceId().equals(request.getToDeviceId())) {
            throw new BusinessException(400, "当前旧机与意向新机不能相同");
        }
        DeviceDetailVO fromDevice = deviceService.getDetailById(request.getFromDeviceId());
        DeviceDetailVO toDevice = deviceService.getDetailById(request.getToDeviceId());
        if (!fromDevice.getCategory().equals(toDevice.getCategory())) {
            throw new BusinessException(400, "换机体检仅支持同品类设备对比");
        }
        UpgradeCheckVO report = computeUpgradeReport(fromDevice, toDevice, request.getPainPoints());
        rateLimiter.checkAndAcquire(resolveRateLimitKey(clientIp));

        String pinnedProvider = providerService.getActiveProvider();
        String customNeed = request.getCustomNeed() == null ? "" : request.getCustomNeed().trim();
        String ragQuery = fromDevice.getName() + " " + toDevice.getName() + " 换机 升级";
        String systemPrompt = buildUpgradeSystemPrompt();
        String userPrompt = buildUpgradeUserPrompt(fromDevice, toDevice, report, customNeed);

        return launchDecisionStream(
                "report", report, pinnedProvider, ragQuery, systemPrompt, userPrompt
        );
    }

    // ==================== 规则评分引擎：多机场景预评 ====================

    private List<DeviceDetailVO> loadValidatedCompareDevices(List<Long> rawIds) {
        Set<Long> uniqueIds = new LinkedHashSet<>(rawIds);
        if (uniqueIds.size() < 2 || uniqueIds.size() > 4) {
            throw new BusinessException(400, "请选择 2 至 4 台不重复的设备进行裁决");
        }
        List<DeviceDetailVO> devices = new ArrayList<>(uniqueIds.size());
        String category = null;
        for (Long id : uniqueIds) {
            DeviceDetailVO detail = deviceService.getDetailById(id);
            if (category == null) {
                category = detail.getCategory();
            } else if (!category.equals(detail.getCategory())) {
                throw new BusinessException(400, "仅支持同品类设备对比");
            }
            devices.add(detail);
        }
        return devices;
    }

    private CompareRuleVerdictVO computeCompareRule(List<DeviceDetailVO> devices, String scenarioKey) {
        String category = devices.get(0).getCategory();
        String scenarioLabel = SCENARIO_LABELS.getOrDefault(scenarioKey, "日常综合均衡");

        Map<Long, DeviceMetrics> metricsMap = new LinkedHashMap<>();
        Map<Long, Double> rawScores = new LinkedHashMap<>();
        Map<Long, List<String>> strengthsMap = new LinkedHashMap<>();
        Map<Long, List<String>> watchoutsMap = new LinkedHashMap<>();
        for (DeviceDetailVO d : devices) {
            metricsMap.put(d.getId(), DeviceMetricParser.extract(d));
            rawScores.put(d.getId(), 65.0);
            strengthsMap.put(d.getId(), new ArrayList<>());
            watchoutsMap.put(d.getId(), new ArrayList<>());
        }

        List<DimensionWinnerVO> dimensions = new ArrayList<>();
        Map<String, Double> weights = scenarioWeights(scenarioKey);

        scoreDimension("battery", "续航与电量", devices, metricsMap, DeviceMetrics::battery, false,
                weights.getOrDefault("battery", 1.0), dimensions, rawScores, strengthsMap, watchoutsMap, "电量与续航更充裕");
        scoreDimension("charging", "充电效率", devices, metricsMap, DeviceMetrics::chargingWatt, false,
                weights.getOrDefault("charging", 0.9), dimensions, rawScores, strengthsMap, watchoutsMap, "充电功率更快");
        scoreDimension("weight", "轻薄便携", devices, metricsMap, DeviceMetrics::weightGrams, true,
                weights.getOrDefault("weight", 1.0), dimensions, rawScores, strengthsMap, watchoutsMap, "机身更轻便");
        scoreDimension("thickness", "机身厚度", devices, metricsMap, DeviceMetrics::thicknessMm, true,
                weights.getOrDefault("thickness", 0.7), dimensions, rawScores, strengthsMap, watchoutsMap, "机身更纤薄");
        scoreDimension("screen", "屏幕高刷", devices, metricsMap, DeviceMetrics::refreshRateHz, false,
                weights.getOrDefault("screen", 0.8), dimensions, rawScores, strengthsMap, watchoutsMap, "刷新率规格更高");
        scoreDimension("ram", "内存规格", devices, metricsMap, DeviceMetrics::maxRamGb, false,
                weights.getOrDefault("ram", 0.85), dimensions, rawScores, strengthsMap, watchoutsMap, "内存上限更高");
        scoreDimension("storage", "存储空间", devices, metricsMap, DeviceMetrics::maxStorageGb, false,
                weights.getOrDefault("storage", 0.85), dimensions, rawScores, strengthsMap, watchoutsMap, "存储上限更大");
        scoreDimension("camera", "主摄像素", devices, metricsMap, DeviceMetrics::cameraMp, false,
                weights.getOrDefault("camera", 0.85), dimensions, rawScores, strengthsMap, watchoutsMap, "主摄解析力参数更高");
        scoreDimension("process", "芯片制程", devices, metricsMap, DeviceMetrics::chipProcessNm, true,
                weights.getOrDefault("performance", 1.0), dimensions, rawScores, strengthsMap, watchoutsMap, "芯片制程更先进");
        scoreDimension("freq", "核心频率", devices, metricsMap, DeviceMetrics::chipFreqMhz, false,
                weights.getOrDefault("performance", 0.9), dimensions, rawScores, strengthsMap, watchoutsMap, "主频规格更高");

        // 发布年份较新的机型在软件周期与一代代差上适当加权
        scoreReleaseRecency(devices, metricsMap, rawScores, strengthsMap, watchoutsMap);

        // 仅在“高性价比”场景把入手门槛纳入计分，避免一般场景误导成纯低价胜出
        if ("value".equals(scenarioKey)) {
            scoreLowestPrice(devices, metricsMap, dimensions, rawScores, strengthsMap, watchoutsMap);
        }

        List<DeviceScoreVO> deviceScores = new ArrayList<>();
        for (DeviceDetailVO d : devices) {
            int clamped = (int) Math.max(55, Math.min(98, Math.round(rawScores.get(d.getId()))));
            List<String> strengths = strengthsMap.get(d.getId());
            if (strengths.isEmpty()) {
                strengths.add("整体规格配置均衡");
            }
            List<String> watchouts = watchoutsMap.get(d.getId());
            deviceScores.add(new DeviceScoreVO(
                    d.getId(),
                    d.getName(),
                    d.getSlug(),
                    clamped,
                    strengths.subList(0, Math.min(3, strengths.size())),
                    watchouts.subList(0, Math.min(2, watchouts.size()))
            ));
        }
        deviceScores.sort(Comparator.comparingInt(DeviceScoreVO::getScore).reversed());
        DeviceScoreVO top = deviceScores.get(0);

        String headline = dimensions.isEmpty()
                ? "在「" + scenarioLabel + "」下，各机型账面规格接近，优先推荐「" + top.getDeviceName() + "」，建议结合下方 AI 深度点评决定。"
                : "在「" + scenarioLabel + "」场景下，综合纸面规格「" + top.getDeviceName() + "」占优（核心优势："
                + String.join("、", top.getStrengths()) + "）。";

        return new CompareRuleVerdictVO(
                category,
                scenarioKey,
                scenarioLabel,
                top.getDeviceId(),
                top.getDeviceName(),
                top.getDeviceSlug(),
                headline,
                dimensions,
                deviceScores
        );
    }

    private void scoreDimension(
            String key,
            String label,
            List<DeviceDetailVO> devices,
            Map<Long, DeviceMetrics> metricsMap,
            java.util.function.Function<DeviceMetrics, MetricValue> extractor,
            boolean lowerBetter,
            double weight,
            List<DimensionWinnerVO> dimensions,
            Map<Long, Double> rawScores,
            Map<Long, List<String>> strengthsMap,
            Map<Long, List<String>> watchoutsMap,
            String positiveNote) {
        List<Map.Entry<DeviceDetailVO, MetricValue>> entries = new ArrayList<>();
        String commonUnit = null;
        for (DeviceDetailVO d : devices) {
            MetricValue mv = extractor.apply(metricsMap.get(d.getId()));
            if (mv == null) {
                return;
            }
            if (commonUnit == null) {
                commonUnit = mv.unit();
            } else if (!commonUnit.equals(mv.unit())) {
                return;
            }
            entries.add(Map.entry(d, mv));
        }
        double minVal = entries.stream().mapToDouble(e -> e.getValue().value()).min().orElse(0);
        double maxVal = entries.stream().mapToDouble(e -> e.getValue().value()).max().orElse(0);
        if (Math.abs(maxVal - minVal) < 0.001) {
            return;
        }
        double target = lowerBetter ? minVal : maxVal;
        double worst = lowerBetter ? maxVal : minVal;

        List<Long> winnerIds = new ArrayList<>();
        List<String> winnerNames = new ArrayList<>();
        String winDisplay = "";
        for (Map.Entry<DeviceDetailVO, MetricValue> entry : entries) {
            Long id = entry.getKey().getId();
            double val = entry.getValue().value();
            if (Math.abs(val - target) < 0.001) {
                winnerIds.add(id);
                winnerNames.add(entry.getKey().getName());
                winDisplay = entry.getValue().display();
                rawScores.merge(id, 7.5 * weight, Double::sum);
                strengthsMap.get(id).add(positiveNote + "（" + entry.getValue().display() + "）");
            } else if (Math.abs(val - worst) < 0.001 && weight >= 1.1) {
                rawScores.merge(id, -2.5 * weight, Double::sum);
                watchoutsMap.get(id).add(label + "相对偏弱（" + entry.getValue().display() + "）");
            }
        }
        if (winnerIds.size() < devices.size()) {
            dimensions.add(new DimensionWinnerVO(
                    key, label, winnerIds, winnerNames, positiveNote + "（" + winDisplay + "）"
            ));
        }
    }

    private void scoreReleaseRecency(
            List<DeviceDetailVO> devices,
            Map<Long, DeviceMetrics> metricsMap,
            Map<Long, Double> rawScores,
            Map<Long, List<String>> strengthsMap,
            Map<Long, List<String>> watchoutsMap) {
        Integer newest = null;
        Integer oldest = null;
        for (DeviceDetailVO d : devices) {
            Integer m = metricsMap.get(d.getId()).releaseEpochMonths();
            if (m == null) {
                return;
            }
            if (newest == null || m > newest) {
                newest = m;
            }
            if (oldest == null || m < oldest) {
                oldest = m;
            }
        }
        if (newest == null || oldest == null || newest - oldest < 6) {
            return;
        }
        for (DeviceDetailVO d : devices) {
            int m = metricsMap.get(d.getId()).releaseEpochMonths();
            if (m == newest) {
                rawScores.merge(d.getId(), 4.0, Double::sum);
                strengthsMap.get(d.getId()).add("发布时间更新（" + d.getReleased() + "）");
            } else if (newest - m >= 12) {
                watchoutsMap.get(d.getId()).add("上市时间较早（" + d.getReleased() + "）");
            }
        }
    }

    private void scoreLowestPrice(
            List<DeviceDetailVO> devices,
            Map<Long, DeviceMetrics> metricsMap,
            List<DimensionWinnerVO> dimensions,
            Map<Long, Double> rawScores,
            Map<Long, List<String>> strengthsMap,
            Map<Long, List<String>> watchoutsMap) {
        BigDecimal min = null;
        BigDecimal max = null;
        for (DeviceDetailVO d : devices) {
            BigDecimal p = metricsMap.get(d.getId()).lowestPrice();
            if (p == null) {
                return;
            }
            if (min == null || p.compareTo(min) < 0) {
                min = p;
            }
            if (max == null || p.compareTo(max) > 0) {
                max = p;
            }
        }
        if (min == null || max == null || min.compareTo(max) == 0) {
            return;
        }
        List<Long> winnerIds = new ArrayList<>();
        List<String> winnerNames = new ArrayList<>();
        for (DeviceDetailVO d : devices) {
            BigDecimal p = metricsMap.get(d.getId()).lowestPrice();
            if (p.compareTo(min) == 0) {
                winnerIds.add(d.getId());
                winnerNames.add(d.getName());
                rawScores.merge(d.getId(), 11.0, Double::sum);
                strengthsMap.get(d.getId()).add("起售门槛更低（¥" + p.longValue() + "）");
            } else if (p.compareTo(max) == 0) {
                watchoutsMap.get(d.getId()).add("预算门槛较高（¥" + p.longValue() + " 起）");
            }
        }
        dimensions.add(new DimensionWinnerVO(
                "price", "入手预算", winnerIds, winnerNames, "起售价更具性价比（¥" + min.longValue() + " 起）"
        ));
    }

    private Map<String, Double> scenarioWeights(String scenario) {
        return switch (scenario) {
            case "battery" -> Map.of("battery", 2.0, "charging", 1.7, "weight", 0.7, "performance", 0.8);
            case "portable", "office" -> Map.of("weight", 2.0, "thickness", 1.6, "battery", 1.3, "charging", 1.0);
            case "gaming", "performance" -> Map.of("performance", 2.0, "screen", 1.5, "ram", 1.4, "battery", 1.1, "charging", 1.1);
            case "camera" -> Map.of("camera", 2.0, "storage", 1.5, "screen", 1.2, "battery", 1.0);
            case "creative" -> Map.of("performance", 1.8, "ram", 1.8, "storage", 1.7, "screen", 1.3);
            case "efficiency" -> Map.of("performance", 1.6, "battery", 1.6, "weight", 1.2);
            case "value" -> Map.of("battery", 1.1, "storage", 1.1, "performance", 1.1);
            default -> Map.of("battery", 1.1, "charging", 1.0, "weight", 1.0, "performance", 1.1, "storage", 1.0, "ram", 1.0);
        };
    }

    private String normalizeScenario(String scenario) {
        if (scenario == null || scenario.isBlank()) {
            return "balanced";
        }
        String key = scenario.trim().toLowerCase(Locale.ROOT);
        return SCENARIO_LABELS.containsKey(key) ? key : "balanced";
    }

    // ==================== 换机体检量化引擎（含芯片跨代穿透） ====================

    private UpgradeCheckVO computeUpgradeReport(DeviceDetailVO fromDevice, DeviceDetailVO toDevice, List<String> painPoints) {
        DeviceMetrics fromM = DeviceMetricParser.extract(fromDevice);
        DeviceMetrics toM = DeviceMetricParser.extract(toDevice);

        Integer gapMonths = (fromM.releaseEpochMonths() != null && toM.releaseEpochMonths() != null)
                ? toM.releaseEpochMonths() - fromM.releaseEpochMonths()
                : null;
        String gapLabel = DeviceMetricParser.formatReleaseGap(fromM.releaseEpochMonths(), toM.releaseEpochMonths());

        BigDecimal fromPrice = fromM.lowestPrice();
        BigDecimal toPrice = toM.lowestPrice();
        BigDecimal priceDiff = (fromPrice != null && toPrice != null) ? toPrice.subtract(fromPrice) : null;
        String priceSummary = buildPriceSummary(fromPrice, toPrice, priceDiff);

        List<UpgradeMetricDeltaVO> deltas = new ArrayList<>();
        List<String> highlights = new ArrayList<>();
        List<String> tradeoffs = new ArrayList<>();

        double score = 50.0;
        if (gapMonths != null) {
            if (gapMonths >= 36) {
                score += 18;
                highlights.add("发布时间" + gapLabel + "，平台与综合体验代差明显");
            } else if (gapMonths >= 24) {
                score += 13;
                highlights.add("发布时间" + gapLabel + "，正处于主流换机窗口期");
            } else if (gapMonths >= 12) {
                score += 6;
            } else if (gapMonths < 0) {
                score -= 18;
                tradeoffs.add("意向机型发布时间早于当前设备（" + gapLabel + "）");
            }
        }

        score += appendMetricDelta("battery", "电池 / 续航", fromM.battery(), toM.battery(), false, 1.4, deltas, highlights, tradeoffs);
        score += appendMetricDelta("charging", "快充功率", fromM.chargingWatt(), toM.chargingWatt(), false, 1.0, deltas, highlights, tradeoffs);
        score += appendMetricDelta("weight", "机身重量", fromM.weightGrams(), toM.weightGrams(), true, 0.9, deltas, highlights, tradeoffs);
        score += appendMetricDelta("thickness", "机身厚度", fromM.thicknessMm(), toM.thicknessMm(), true, 0.6, deltas, highlights, tradeoffs);
        score += appendMetricDelta("screen", "屏幕刷新率", fromM.refreshRateHz(), toM.refreshRateHz(), false, 0.9, deltas, highlights, tradeoffs);
        score += appendMetricDelta("ram", "内存上限", fromM.maxRamGb(), toM.maxRamGb(), false, 0.9, deltas, highlights, tradeoffs);
        score += appendMetricDelta("storage", "存储上限", fromM.maxStorageGb(), toM.maxStorageGb(), false, 0.9, deltas, highlights, tradeoffs);

        // 芯片跨代穿透：整机自动读取 relatedChips 并在库内查出完整芯片规格，芯片品类则直接对比两颗芯片本身。
        UpgradeChipComparisonVO chipComparison = buildChipComparison(fromDevice, toDevice);
        if (chipComparison.isAvailable()) {
            Double fromNm = parseNmFromText(chipComparison.getFromChipProcess());
            Double toNm = parseNmFromText(chipComparison.getToChipProcess());
            if (fromNm != null && toNm != null && toNm < fromNm) {
                score += 9.0;
                highlights.add("芯片制程由 " + chipComparison.getFromChipProcess() + " 跨代升级至 " + chipComparison.getToChipProcess());
            } else if (fromNm != null && toNm != null && toNm > fromNm) {
                score -= 6.0;
                tradeoffs.add("意向机型芯片制程（" + chipComparison.getToChipProcess() + "）不如当前芯片（" + chipComparison.getFromChipProcess() + "）先进");
            }
            if (chipComparison.getFromChipName() != null && chipComparison.getToChipName() != null
                    && chipComparison.getFromChipName().equalsIgnoreCase(chipComparison.getToChipName())) {
                score -= 5.0;
                tradeoffs.add("两款设备搭载同一颗核心芯片（" + chipComparison.getToChipName() + "），核心性能无代差");
            }
        }

        List<PainPointFindingVO> findings = evaluatePainPoints(painPoints, deltas, gapMonths, chipComparison, fromDevice, toDevice);
        for (PainPointFindingVO f : findings) {
            if ("improved".equals(f.getStatus())) {
                score += 5.5;
            } else if ("regressed".equals(f.getStatus())) {
                score -= 6.5;
            }
        }

        int finalScore = (int) Math.max(15, Math.min(98, Math.round(score)));
        String level;
        String label;
        String summary;
        if (finalScore >= 72) {
            level = "RECOMMEND_NOW";
            label = "强烈建议升级";
            summary = "从「" + fromDevice.getName() + "」升级至「" + toDevice.getName() + "」在核心体验上存在清晰跨代跃升，换机获得感强。";
        } else if (finalScore >= 50) {
            level = "WAIT_DISCOUNT";
            label = "可趁好价升级";
            summary = "「" + toDevice.getName() + "」在部分维度有提升，但并非全面碾压；若当前旧机尚可支撑，建议等大促或明确痛点再入手。";
        } else {
            level = "HOLD_CURRENT";
            label = "建议再战一年";
            summary = "两款设备核心差距偏小或存在明显取舍项，现阶段从「" + fromDevice.getName() + "」更换的性价比不高，建议继续观望下一代。";
        }

        if (highlights.isEmpty()) {
            highlights.add("两款机型纸面核心维度较为接近，建议结合下方 AI 换机诊断判断实际体验差异");
        }

        return new UpgradeCheckVO(
                fromDevice.getCategory(),
                toCompactBrief(fromDevice),
                toCompactBrief(toDevice),
                gapMonths,
                gapLabel,
                fromPrice,
                toPrice,
                priceDiff,
                priceSummary,
                finalScore,
                level,
                label,
                summary,
                highlights.subList(0, Math.min(4, highlights.size())),
                tradeoffs.subList(0, Math.min(3, tradeoffs.size())),
                deltas,
                chipComparison,
                findings
        );
    }

    private double appendMetricDelta(
            String key,
            String label,
            MetricValue fromVal,
            MetricValue toVal,
            boolean lowerBetter,
            double weight,
            List<UpgradeMetricDeltaVO> deltas,
            List<String> highlights,
            List<String> tradeoffs) {
        if (fromVal == null || toVal == null || !fromVal.unit().equals(toVal.unit())) {
            return 0.0;
        }
        double diff = toVal.value() - fromVal.value();
        int pct = fromVal.value() > 0 ? (int) Math.round((diff / fromVal.value()) * 100.0) : 0;
        if (Math.abs(diff) < 0.01) {
            deltas.add(new UpgradeMetricDeltaVO(key, label, fromVal.display(), toVal.display(), "基本持平", 0, "same", "neutral"));
            return 0.0;
        }
        boolean positive = lowerBetter ? diff < 0 : diff > 0;
        String direction = diff > 0 ? "up" : "down";
        String impact = positive ? "positive" : "negative";
        String sign = diff > 0 ? "+" : "-";
        String unitDisplay = "g".equals(fromVal.unit()) && Math.abs(diff) >= 1000
                ? String.format(Locale.ROOT, "%.2fkg", Math.abs(diff) / 1000.0)
                : DeviceMetricParser.formatNumber(Math.abs(diff)) + fromVal.unit();
        String deltaText = sign + unitDisplay + (Math.abs(pct) >= 2 ? "（" + (pct > 0 ? "+" : "") + pct + "%）" : "");
        deltas.add(new UpgradeMetricDeltaVO(key, label, fromVal.display(), toVal.display(), deltaText, pct, direction, impact));

        double absPct = Math.abs(pct);
        if (positive && absPct >= 12) {
            highlights.add(label + "：" + fromVal.display() + " → " + toVal.display() + "（" + deltaText + "）");
            return Math.min(12.0, (absPct / 10.0) * 2.4 * weight);
        } else if (positive && absPct >= 4) {
            return 3.0 * weight;
        } else if (!positive && absPct >= 10) {
            tradeoffs.add(label + "有所回落：" + fromVal.display() + " → " + toVal.display() + "（" + deltaText + "）");
            return -Math.min(9.0, (absPct / 12.0) * 2.2 * weight);
        }
        return 0.0;
    }

    private UpgradeChipComparisonVO buildChipComparison(DeviceDetailVO fromDevice, DeviceDetailVO toDevice) {
        Device fromChipEntity = resolvePrimaryChip(fromDevice);
        Device toChipEntity = resolvePrimaryChip(toDevice);
        if (fromChipEntity == null && toChipEntity == null) {
            return new UpgradeChipComparisonVO(false, null, null, null, null, null, null, null,
                    null, null, null, null, null, null, "当前品类暂无可穿透对比的独立芯片档案");
        }
        String chipCategory = toChipEntity != null ? toChipEntity.getCategory() : fromChipEntity.getCategory();
        String fromProcess = fromChipEntity != null ? ChipSpecMatcher.formatProcessNode(ChipSpecMatcher.extractProcessNm(fromChipEntity.getSpecs())) : "未收录";
        String toProcess = toChipEntity != null ? ChipSpecMatcher.formatProcessNode(ChipSpecMatcher.extractProcessNm(toChipEntity.getSpecs())) : "未收录";
        String fromFreq = fromChipEntity != null ? emptyFallback(ChipSpecMatcher.extractMaxFreqText(fromChipEntity.getSpecs()), "—") : "—";
        String toFreq = toChipEntity != null ? emptyFallback(ChipSpecMatcher.extractMaxFreqText(toChipEntity.getSpecs()), "—") : "—";
        String fromCore = fromChipEntity != null ? emptyFallback(ChipSpecMatcher.extractCoreSummary(fromChipEntity.getSpecs()), "—") : "—";
        String toCore = toChipEntity != null ? emptyFallback(ChipSpecMatcher.extractCoreSummary(toChipEntity.getSpecs()), "—") : "—";

        String summary;
        if (fromChipEntity != null && toChipEntity != null) {
            if (fromChipEntity.getId().equals(toChipEntity.getId())) {
                summary = "两款设备均搭载「" + toChipEntity.getName() + "」，处理器平台完全一致。";
            } else {
                summary = "处理器平台由「" + fromChipEntity.getName() + "」（" + fromProcess + "）升级至「"
                        + toChipEntity.getName() + "」（" + toProcess + "）。";
            }
        } else {
            Device single = toChipEntity != null ? toChipEntity : fromChipEntity;
            summary = "已定位芯片档案「" + single.getName() + "」（" + (toChipEntity != null ? toProcess : fromProcess) + "），另一款设备芯片规格可参考详规表。";
        }

        return new UpgradeChipComparisonVO(
                true,
                chipCategory,
                fromChipEntity != null ? fromChipEntity.getId() : null,
                fromChipEntity != null ? fromChipEntity.getSlug() : null,
                fromChipEntity != null ? fromChipEntity.getName() : null,
                fromProcess,
                fromFreq,
                fromCore,
                toChipEntity != null ? toChipEntity.getId() : null,
                toChipEntity != null ? toChipEntity.getSlug() : null,
                toChipEntity != null ? toChipEntity.getName() : null,
                toProcess,
                toFreq,
                toCore,
                summary
        );
    }

    private Device resolvePrimaryChip(DeviceDetailVO detail) {
        if (CHIP_CATEGORIES.contains(detail.getCategory())) {
            return deviceMapper.selectById(detail.getId());
        }
        if (detail.getRelatedChips() != null && !detail.getRelatedChips().isEmpty()) {
            Long chipId = detail.getRelatedChips().get(0).getId();
            if (chipId != null) {
                return deviceMapper.selectById(chipId);
            }
        }
        return null;
    }

    private List<PainPointFindingVO> evaluatePainPoints(
            List<String> painPoints,
            List<UpgradeMetricDeltaVO> deltas,
            Integer gapMonths,
            UpgradeChipComparisonVO chipComp,
            DeviceDetailVO fromDevice,
            DeviceDetailVO toDevice) {
        List<PainPointFindingVO> result = new ArrayList<>();
        if (painPoints == null || painPoints.isEmpty()) {
            return result;
        }
        Map<String, UpgradeMetricDeltaVO> deltaByKey = new LinkedHashMap<>();
        for (UpgradeMetricDeltaVO d : deltas) {
            deltaByKey.put(d.getKey(), d);
        }
        Set<String> dedup = new LinkedHashSet<>(painPoints);
        for (String rawKey : dedup) {
            String key = rawKey == null ? "" : rawKey.trim().toLowerCase(Locale.ROOT);
            if (!PAIN_POINT_LABELS.containsKey(key)) {
                continue;
            }
            String label = PAIN_POINT_LABELS.get(key);
            switch (key) {
                case "battery" -> result.add(findingFromDelta(key, label, deltaByKey.get("battery"), "电池容量与续航规格"));
                case "charging" -> result.add(findingFromDelta(key, label, deltaByKey.get("charging"), "充电功率"));
                case "weight" -> result.add(findingFromDelta(key, label, deltaByKey.get("weight"), "机身重量"));
                case "storage" -> result.add(findingFromDelta(key, label, deltaByKey.get("storage"), "最高可选存储"));
                case "screen" -> result.add(findingFromDelta(key, label, deltaByKey.get("screen"), "屏幕刷新率"));
                case "performance" -> {
                    if (chipComp != null && chipComp.isAvailable() && chipComp.getFromChipId() != null
                            && chipComp.getToChipId() != null && chipComp.getFromChipId().equals(chipComp.getToChipId())) {
                        result.add(new PainPointFindingVO(key, label, "flat", "提升有限", "两款设备使用同一颗芯片，流畅度提升有限。"));
                    } else if (gapMonths != null && gapMonths >= 24) {
                        result.add(new PainPointFindingVO(key, label, "improved", "明显改善",
                                "平台跨越 " + (gapMonths / 12) + " 年以上代差" + (chipComp != null && chipComp.isAvailable() ? "，" + chipComp.getSummary() : "，芯片与内存带宽提升明显。")));
                    } else if (gapMonths != null && gapMonths < 0) {
                        result.add(new PainPointFindingVO(key, label, "regressed", "可能倒退", "意向机型发布更早，难以缓解卡顿痛点。"));
                    } else {
                        result.add(new PainPointFindingVO(key, label, "moderate", "小幅提升", "同代或隔代切换，建议重点对比高负载温控与内存容量。"));
                    }
                }
                case "camera" -> {
                    if (gapMonths != null && gapMonths >= 24) {
                        result.add(new PainPointFindingVO(key, label, "improved", "明显改善", "隔代以上传感器、计算摄影与焦段覆盖通常有大幅进步，详见下方 AI 影像拆解。"));
                    } else {
                        result.add(new PainPointFindingVO(key, label, "moderate", "视定位而定", "两款机型年代接近，影像差距更取决于产品定位（标准版/Pro/Ultra）。"));
                    }
                }
                default -> result.add(new PainPointFindingVO(key, label, "moderate", "结合 AI 评估",
                        "已纳入「" + fromDevice.getName() + " → " + toDevice.getName() + "」综合换机评估维度。"));
            }
        }
        return result;
    }

    private PainPointFindingVO findingFromDelta(String key, String label, UpgradeMetricDeltaVO delta, String subject) {
        if (delta == null) {
            return new PainPointFindingVO(key, label, "moderate", "需看详规", "该维度缺少同量纲纸面数据，建议参考下方 AI 换机诊断。");
        }
        if ("positive".equals(delta.getImpact())) {
            int absPct = delta.getPercentChange() == null ? 0 : Math.abs(delta.getPercentChange());
            if (absPct >= 12) {
                return new PainPointFindingVO(key, label, "improved", "明显改善",
                        subject + "从 " + delta.getFromDisplay() + " 提升至 " + delta.getToDisplay() + "（" + delta.getDeltaText() + "）。");
            }
            return new PainPointFindingVO(key, label, "moderate", "小幅改善",
                    subject + "从 " + delta.getFromDisplay() + " 调整至 " + delta.getToDisplay() + "（" + delta.getDeltaText() + "）。");
        }
        if ("negative".equals(delta.getImpact())) {
            return new PainPointFindingVO(key, label, "regressed", "可能加重",
                    subject + "从 " + delta.getFromDisplay() + " 变为 " + delta.getToDisplay() + "（" + delta.getDeltaText() + "），与你的痛点方向相反。");
        }
        return new PainPointFindingVO(key, label, "flat", "基本持平", subject + "两款设备基本持平（" + delta.getToDisplay() + "）。");
    }

    private String buildPriceSummary(BigDecimal fromPrice, BigDecimal toPrice, BigDecimal diff) {
        if (toPrice == null) {
            return "意向新机暂未收录官方起售价";
        }
        if (fromPrice == null || diff == null) {
            return "意向新机参考起售价 ¥" + toPrice.longValue();
        }
        long diffVal = diff.longValue();
        if (diffVal == 0) {
            return "意向新机 ¥" + toPrice.longValue() + " 起（与旧机发售起售价持平）";
        }
        String sign = diffVal > 0 ? "+" : "-";
        return "意向新机 ¥" + toPrice.longValue() + " 起（较旧机起售价 " + sign + "¥" + Math.abs(diffVal) + "）";
    }

    private DeviceBriefVO toCompactBrief(DeviceDetailVO d) {
        DeviceBriefVO vo = new DeviceBriefVO();
        vo.setId(d.getId());
        vo.setSlug(d.getSlug());
        vo.setCategory(d.getCategory());
        vo.setBrand(d.getBrand());
        vo.setParentBrand(d.getParentBrand());
        vo.setRootBrand(d.getRootBrand());
        vo.setName(d.getName());
        vo.setReleased(d.getReleased());
        vo.setPrice(d.getPrice());
        vo.setPriceValue(d.getPriceValue());
        vo.setSummary(d.getSummary());
        vo.setImage(d.getImage());
        vo.setSpecs(d.getSpecs());
        vo.setFavorited(d.getFavorited());
        return vo;
    }

    private Double parseNmFromText(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        return ChipSpecMatcher.extractProcessNm(Map.of("制程", text));
    }

    private String emptyFallback(String val, String fallback) {
        return (val == null || val.isBlank()) ? fallback : val;
    }

    // ==================== 统一流式决策引擎（先发规则事件，再流式 AI 点评） ====================

    private SseEmitter launchDecisionStream(
            String initialEventName,
            Object initialPayload,
            String pinnedProvider,
            String ragQuery,
            String systemPrompt,
            String userPrompt) {
        SseEmitter emitter = new SseEmitter(SSE_TIMEOUT_MS);
        AtomicBoolean disconnected = new AtomicBoolean(false);
        AtomicReference<Disposable> subscriptionRef = new AtomicReference<>();
        AtomicReference<CountDownLatch> latchRef = new AtomicReference<>();
        AtomicReference<Future<?>> ragFutureRef = new AtomicReference<>();
        long deadlineNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(STREAM_BUDGET_MS);

        Runnable cancelActive = () -> {
            disconnected.set(true);
            Future<?> ragFuture = ragFutureRef.getAndSet(null);
            if (ragFuture != null) {
                ragFuture.cancel(true);
            }
            Disposable sub = subscriptionRef.getAndSet(null);
            if (sub != null && !sub.isDisposed()) {
                sub.dispose();
            }
            CountDownLatch latch = latchRef.get();
            if (latch != null) {
                latch.countDown();
            }
        };

        emitter.onCompletion(cancelActive);
        emitter.onTimeout(() -> {
            cancelActive.run();
            safeComplete(emitter);
        });
        emitter.onError(ex -> cancelActive.run());

        try {
            aiStreamExecutor.execute(() -> runDecisionStream(
                    emitter, disconnected, subscriptionRef, latchRef, ragFutureRef, deadlineNanos,
                    initialEventName, initialPayload, pinnedProvider, ragQuery, systemPrompt, userPrompt
            ));
        } catch (RejectedExecutionException ex) {
            cancelActive.run();
            throw new BusinessException(503, "当前分析请求较多，请稍后再试");
        }
        return emitter;
    }

    private void runDecisionStream(
            SseEmitter emitter,
            AtomicBoolean disconnected,
            AtomicReference<Disposable> subscriptionRef,
            AtomicReference<CountDownLatch> latchRef,
            AtomicReference<Future<?>> ragFutureRef,
            long deadlineNanos,
            String initialEventName,
            Object initialPayload,
            String pinnedProvider,
            String ragQuery,
            String systemPrompt,
            String userPrompt) {
        if (disconnected.get()) {
            return;
        }
        // 第一阶段：毫秒级下发确定性规则评估结果，前端立即呈现，不让用户干等大模型首字。
        sendEvent(emitter, disconnected, initialEventName, initialPayload);
        if (disconnected.get()) {
            return;
        }

        var active = providerService.resolveModelForProvider(pinnedProvider);
        String activeProvider = active.provider();
        String modelName = active.name();
        if (!active.ready()) {
            String reason = AiProviderService.PROVIDER_OLLAMA.equals(activeProvider)
                    ? "本地 Ollama 尚未就绪，已展示基于真实规格的规则裁决"
                    : "在线大模型未配置密钥，已展示基于真实规格的规则裁决";
            Map<String, Object> meta = new LinkedHashMap<>();
            meta.put("provider", activeProvider);
            meta.put("model", modelName);
            meta.put("aiAvailable", false);
            meta.put("ragHits", 0);
            meta.put("fallbackReason", reason);
            sendEvent(emitter, disconnected, "meta", meta);
            sendEvent(emitter, disconnected, "done", Map.of("finishReason", "rule_only"));
            safeComplete(emitter);
            return;
        }

        try {
            List<AiKnowledgeService.KnowledgeHit> ragHits = searchRagQuietly(ragQuery, activeProvider, deadlineNanos, disconnected, ragFutureRef);
            if (disconnected.get()) {
                return;
            }
            Map<String, Object> meta = new LinkedHashMap<>();
            meta.put("provider", activeProvider);
            meta.put("model", modelName);
            meta.put("aiAvailable", true);
            meta.put("ragHits", ragHits.size());
            sendEvent(emitter, disconnected, "meta", meta);

            String enrichedUserPrompt = appendRagSnippets(userPrompt, ragHits);
            ChatClient chatClient = ChatClient.builder(active.model()).build();
            Flux<String> flux = chatClient.prompt()
                    .system(systemPrompt)
                    .user(enrichedUserPrompt)
                    .stream()
                    .content();

            CountDownLatch latch = new CountDownLatch(1);
            latchRef.set(latch);
            AtomicReference<Throwable> streamError = new AtomicReference<>();

            Disposable sub = flux.subscribe(
                    chunk -> {
                        if (disconnected.get()) {
                            Disposable current = subscriptionRef.getAndSet(null);
                            if (current != null && !current.isDisposed()) {
                                current.dispose();
                            }
                            latch.countDown();
                            return;
                        }
                        if (chunk != null && !chunk.isEmpty()) {
                            sendEvent(emitter, disconnected, "delta", Map.of("content", chunk));
                        }
                    },
                    err -> {
                        streamError.set(err);
                        latch.countDown();
                    },
                    latch::countDown
            );
            subscriptionRef.set(sub);

            long remainMs = Math.max(1_000L, TimeUnit.NANOSECONDS.toMillis(deadlineNanos - System.nanoTime()));
            boolean finished = latch.await(remainMs, TimeUnit.MILLISECONDS);
            Disposable leftover = subscriptionRef.getAndSet(null);
            if (leftover != null && !leftover.isDisposed()) {
                leftover.dispose();
            }
            if (disconnected.get()) {
                return;
            }
            if (!finished) {
                sendEvent(emitter, disconnected, "error", Map.of("code", 504, "message", "AI 点评生成超时，已保留规则裁决结果"));
                safeComplete(emitter);
                return;
            }
            if (streamError.get() != null) {
                log.warn("对比/换机 AI 流式点评异常: {}", streamError.get().getMessage());
                sendEvent(emitter, disconnected, "error", Map.of("code", 502, "message", "AI 引擎暂不可用，已保留规则裁决结果"));
                safeComplete(emitter);
                return;
            }
            sendEvent(emitter, disconnected, "done", Map.of("finishReason", "stop"));
            safeComplete(emitter);
        } catch (Exception ex) {
            log.warn("对比/换机 AI 决策任务执行失败: {}", ex.getMessage());
            sendEvent(emitter, disconnected, "error", Map.of("code", 500, "message", "AI 点评中断，已保留规则裁决结果"));
            safeComplete(emitter);
        }
    }

    private List<AiKnowledgeService.KnowledgeHit> searchRagQuietly(
            String query,
            String activeProvider,
            long deadlineNanos,
            AtomicBoolean disconnected,
            AtomicReference<Future<?>> ragFutureRef) {
        if (disconnected.get()) {
            return List.of();
        }
        long budget = Math.min(RAG_TIMEOUT_MS, Math.max(0L, TimeUnit.NANOSECONDS.toMillis(deadlineNanos - System.nanoTime()) - 3_000L));
        if (budget < 400L) {
            return List.of();
        }
        Future<List<AiKnowledgeService.KnowledgeHit>> future = null;
        try {
            future = ((java.util.concurrent.ExecutorService) aiRagExecutor)
                    .submit(() -> knowledgeService.search(query, 3, activeProvider));
            ragFutureRef.set(future);
            return future.get(budget, TimeUnit.MILLISECONDS);
        } catch (Exception ex) {
            if (future != null) {
                future.cancel(true);
            }
            return List.of();
        } finally {
            ragFutureRef.set(null);
        }
    }

    private String buildCompareSystemPrompt() {
        return """
                你是数码硬件平台的资深选机裁决顾问。请严格依据提供的真实设备参数、详细规格、SKU 报价、规则预评与站内评测摘录，给出客观、克制、一针见血的中文购机裁决。
                硬性格式要求（禁止输出 Markdown 井号标题如 # / ## / ###，禁止使用星号加粗 **）：
                必须严格按以下四个分段标题依次输出，每段简洁有力、有真实数据支撑：
                【首选结论】
                用 2 句话直接点名本场景下最推荐的机型及核心赢点。
                【逐机点评】
                每台对比机型占一行，格式为「机型名：核心亮点 + 主要短板」。
                【适合人群】
                用 2~3 条短句分别说明什么需求的买家更适合选哪一台。
                【避坑提醒】
                用 1~2 句指出规格取舍、版本容量选择或价差需要注意的点。
                总字数控制在 280~420 字，严禁编造未提供的参数。
                """;
    }

    private String buildCompareUserPrompt(List<DeviceDetailVO> devices, CompareRuleVerdictVO rule, String customNeed) {
        StringBuilder sb = new StringBuilder();
        sb.append("对比品类：").append(SlugValidator.categoryLabel(rule.getCategory())).append('\n');
        sb.append("目标场景：").append(rule.getScenarioLabel()).append('\n');
        if (!customNeed.isBlank()) {
            sb.append("用户补充诉求：").append(customNeed).append('\n');
        }
        sb.append("规则引擎初评：").append(rule.getHeadline()).append('\n');
        sb.append("\n=== 对比设备真实参数 ===\n");
        for (DeviceDetailVO d : devices) {
            appendDeviceProfile(sb, d);
        }
        return sb.toString();
    }

    private String buildUpgradeSystemPrompt() {
        return """
                你是数码硬件平台的资深换机诊断顾问。用户正犹豫是否从「当前在用旧机」升级到「意向新机」。请严格基于给定的跨代量化数据、芯片跨代对比、用户勾选痛点与站内评测，给出直白中肯的中文换机建议。
                硬性格式要求（禁止输出 Markdown 井号标题如 # / ## / ###，禁止使用星号加粗 **）：
                必须严格按以下三个分段标题依次输出：
                【换机结论】
                用 2 句话直接判断“值得立刻换 / 等降价再换 / 建议再战一年”，说明最能感知的代际变化。
                【痛点解决度】
                针对用户勾选的痛点与真实参数变化，逐项点评哪些能立竿见影解决、哪些提升有限或有倒退。
                【版本与时机建议】
                结合新机 SKU 报价与旧机现状，给 1~2 条务实的存储版本选择或入手时机建议。
                总字数控制在 260~380 字，严禁编造参数。
                """;
    }

    private String buildUpgradeUserPrompt(DeviceDetailVO fromDevice, DeviceDetailVO toDevice, UpgradeCheckVO report, String customNeed) {
        StringBuilder sb = new StringBuilder();
        sb.append("品类：").append(SlugValidator.categoryLabel(report.getCategory())).append('\n');
        sb.append("年代跨度：").append(report.getReleaseGapLabel()).append('\n');
        sb.append("价格参考：").append(report.getPriceSummary()).append('\n');
        sb.append("量化换机分：").append(report.getUpgradeScore()).append("/100（").append(report.getVerdictLabel()).append("）\n");
        if (!customNeed.isBlank()) {
            sb.append("用户补充说明：").append(customNeed).append('\n');
        }
        if (report.getChipComparison() != null && report.getChipComparison().isAvailable()) {
            sb.append("芯片跨代：").append(report.getChipComparison().getSummary()).append('\n');
        }
        if (!report.getMetrics().isEmpty()) {
            sb.append("关键指标变化：\n");
            for (UpgradeMetricDeltaVO m : report.getMetrics()) {
                sb.append("- ").append(m.getLabel()).append("：").append(m.getFromDisplay())
                        .append(" → ").append(m.getToDisplay()).append("（").append(m.getDeltaText()).append("）\n");
            }
        }
        if (!report.getPainPointFindings().isEmpty()) {
            sb.append("用户痛点诊断：\n");
            for (PainPointFindingVO f : report.getPainPointFindings()) {
                sb.append("- ").append(f.getLabel()).append("（").append(f.getStatusLabel()).append("）：").append(f.getDetail()).append('\n');
            }
        }
        sb.append("\n=== 当前旧机档案 ===\n");
        appendDeviceProfile(sb, fromDevice);
        sb.append("\n=== 意向新机档案 ===\n");
        appendDeviceProfile(sb, toDevice);
        return sb.toString();
    }

    private void appendDeviceProfile(StringBuilder sb, DeviceDetailVO d) {
        sb.append("机型：").append(d.getName())
                .append(" | 品牌：").append(d.getBrand())
                .append(" | 发布：").append(emptyFallback(d.getReleased(), "未知"))
                .append(" | 报价：").append(emptyFallback(d.getPrice(), "暂无"))
                .append('\n');
        if (d.getSpecs() != null && !d.getSpecs().isEmpty()) {
            sb.append("核心规格：");
            int count = 0;
            for (Map.Entry<String, String> e : d.getSpecs().entrySet()) {
                if (count++ >= 8) {
                    break;
                }
                sb.append(e.getKey()).append('=').append(e.getValue()).append("；");
            }
            sb.append('\n');
        }
        if (d.getSkus() != null && !d.getSkus().isEmpty()) {
            sb.append("版本报价：");
            int count = 0;
            for (DeviceSkuVO sku : d.getSkus()) {
                if (count++ >= 4) {
                    break;
                }
                String label = sku.getLabel() != null && !sku.getLabel().isBlank() ? sku.getLabel() : (emptyFallback(sku.getRam(), "") + "+" + emptyFallback(sku.getRom(), ""));
                String skuPrice = sku.getPrice() != null && !sku.getPrice().isBlank()
                        ? sku.getPrice()
                        : (sku.getPriceValue() != null ? "¥" + sku.getPriceValue().longValue() : "-");
                sb.append(label).append(' ').append(skuPrice).append("；");
            }
            sb.append('\n');
        }
        String compactDetail = condenseDetailSpecs(d.getDetailSpecs(), 420);
        if (!compactDetail.isEmpty()) {
            sb.append("详规摘要：").append(compactDetail).append('\n');
        }
    }

    private String condenseDetailSpecs(DeviceDetailSpecsVO detailSpecs, int maxChars) {
        if (detailSpecs == null || detailSpecs.getSections() == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (DeviceSpecSectionVO section : detailSpecs.getSections()) {
            if (section == null || section.getItems() == null) {
                continue;
            }
            for (DeviceSpecItemVO item : section.getItems()) {
                if (item == null || item.getLabel() == null || item.getValue() == null || item.getValue().isBlank()) {
                    continue;
                }
                String label = item.getLabel().trim();
                if (!label.matches(".*(尺寸|重量|屏幕|显示|摄像|主摄|镜头|电池|充电|芯片|处理器|防尘|防水|接口|内存|存储).*")) {
                    continue;
                }
                String val = item.getValue().trim().replaceAll("\\s+", " ");
                if (val.length() > 56) {
                    val = val.substring(0, 55) + "…";
                }
                String segment = label + ":" + val + "；";
                if (sb.length() + segment.length() > maxChars) {
                    return sb.toString();
                }
                sb.append(segment);
            }
        }
        return sb.toString();
    }

    private String appendRagSnippets(String userPrompt, List<AiKnowledgeService.KnowledgeHit> hits) {
        if (hits == null || hits.isEmpty()) {
            return userPrompt;
        }
        StringBuilder sb = new StringBuilder(userPrompt);
        sb.append("\n=== 站内评测与知识库参考 ===\n");
        for (AiKnowledgeService.KnowledgeHit hit : hits) {
            String snippet = hit.content() == null ? "" : hit.content().trim();
            if (snippet.length() > 260) {
                snippet = snippet.substring(0, 260) + "…";
            }
            sb.append("《").append(hit.title()).append("》：").append(snippet).append('\n');
        }
        return sb.toString();
    }

    private String resolveRateLimitKey(String clientIp) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.isAuthenticated() && auth.getName() != null && !"anonymousUser".equals(auth.getName())) {
            return "user:" + auth.getName();
        }
        return "ip:" + (clientIp == null ? "unknown" : clientIp);
    }

    private void sendEvent(SseEmitter emitter, AtomicBoolean disconnected, String eventName, Object data) {
        if (disconnected.get()) {
            return;
        }
        try {
            emitter.send(SseEmitter.event().name(eventName).data(data));
        } catch (Exception ex) {
            disconnected.set(true);
        }
    }

    private void safeComplete(SseEmitter emitter) {
        try {
            emitter.complete();
        } catch (Exception ignored) {
        }
    }

}
