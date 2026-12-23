package com.example.backend.service.ai;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.backend.common.PageVO;
import com.example.backend.common.SlugValidator;
import com.example.backend.common.StorageUrlNormalizer;
import com.example.backend.dto.DevicePageQueryDTO;
import com.example.backend.entity.Device;
import com.example.backend.entity.UserFavorite;
import com.example.backend.mapper.DeviceCorrectionMapper;
import com.example.backend.mapper.DeviceMapper;
import com.example.backend.mapper.UserFavoriteMapper;
import com.example.backend.service.AiKnowledgeService;
import com.example.backend.service.BrandService;
import com.example.backend.service.DeviceService;
import com.example.backend.vo.AiDeviceCardVO;
import com.example.backend.vo.AiPendingActionVO;
import com.example.backend.vo.BrandTreeVO;
import com.example.backend.vo.CorrectionVO;
import com.example.backend.vo.DeviceBriefVO;
import com.example.backend.vo.DeviceDetailSpecsVO;
import com.example.backend.vo.DeviceDetailVO;
import com.example.backend.vo.DeviceSpecItemVO;
import com.example.backend.vo.DeviceSpecSectionVO;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiFunction;

/**
 * 前台 AI 助手工具集（零敏感权限硬隔离）：
 * 物理上只持有只读查询依赖，不注入任何管理员写服务、密码/角色/状态修改服务或纠错审核服务。
 * 所有会改变用户收藏或页面对比状态的请求只核验真机后生成待确认操作卡片，绝不静默写库。
 */
public class AiSiteTools {

    public static final Set<String> ALLOWED_ACTIONS = Set.of(
            "FAVORITE_DEVICE",
            "UNFAVORITE_DEVICE",
            "ADD_TO_COMPARE",
            "OPEN_CORRECTION",
            "NAVIGATE_DEVICE"
    );

    private record ResolveResult(Device device, List<Device> ambiguousCandidates) {
    }

    private final AiToolContext context;
    private final DeviceService deviceService;
    private final DeviceMapper deviceMapper;
    private final BrandService brandService;
    private final AiKnowledgeService knowledgeService;
    private final UserFavoriteMapper favoriteMapper;
    private final DeviceCorrectionMapper correctionMapper;
    private final BiFunction<String, Integer, List<AiKnowledgeService.KnowledgeHit>> knowledgeSearcher;

    /** 单机详情摘要的硬上限，避免完整规格撑爆大模型上下文预算。 */
    private static final int DETAIL_SPECS_DIGEST_MAX_CHARS = 1500;
    private static final int DETAIL_SPECS_VALUE_MAX_CHARS = 72;

    /** 按外形、屏幕、影像、核心硬件、电池、网络接口等主题排序，越靠前越优先保留。 */
    private static final List<String> DETAIL_SPECS_TOPIC_KEYWORDS = List.of(
            "尺寸", "重量", "外形", "外观", "机身", "材质", "配色", "颜色",
            "屏幕", "显示", "分辨率", "刷新率", "亮度", "对比度",
            "摄像", "影像", "相机", "光圈", "焦距", "镜头", "拍照", "视频拍摄", "视频录制",
            "处理器", "芯片", "cpu", "gpu", "核心", "架构", "制程", "内存", "存储", "闪存", "硬盘", "容量",
            "电池", "续航", "充电", "功耗", "tdp", "电源",
            "防水", "防尘", "抗水", "防护", "网络", "接口", "端口", "usb", "wi-fi", "wlan", "蓝牙",
            "sim", "定位", "通信", "无线", "nfc", "displayport", "hdmi",
            "传感器", "音频", "扬声器", "麦克风", "散热"
    );

    public AiSiteTools(
            AiToolContext context,
            DeviceService deviceService,
            DeviceMapper deviceMapper,
            BrandService brandService,
            AiKnowledgeService knowledgeService,
            UserFavoriteMapper favoriteMapper,
            DeviceCorrectionMapper correctionMapper) {
        this(context, deviceService, deviceMapper, brandService, knowledgeService, favoriteMapper, correctionMapper, null);
    }

    public AiSiteTools(
            AiToolContext context,
            DeviceService deviceService,
            DeviceMapper deviceMapper,
            BrandService brandService,
            AiKnowledgeService knowledgeService,
            UserFavoriteMapper favoriteMapper,
            DeviceCorrectionMapper correctionMapper,
            BiFunction<String, Integer, List<AiKnowledgeService.KnowledgeHit>> knowledgeSearcher) {
        this.context = context;
        this.deviceService = deviceService;
        this.deviceMapper = deviceMapper;
        this.brandService = brandService;
        this.knowledgeService = knowledgeService;
        this.favoriteMapper = favoriteMapper;
        this.correctionMapper = correctionMapper;
        this.knowledgeSearcher = knowledgeSearcher != null
                ? knowledgeSearcher
                : (q, k) -> context.activeProvider() != null
                        ? knowledgeService.search(q, k, context.activeProvider())
                        : knowledgeService.search(q, k);
    }

    @Tool(description = "按品类、品牌、关键词、价格区间检索本站真实在架设备（支持匹配名称、简介及处理器/规格参数），返回最多 6 条设备及核心规格。品类可选 phones/tablets/laptops/headphones/mobile-socs/cpus/gpus。")
    public List<Map<String, Object>> searchDevices(
            @ToolParam(description = "品类标识，可空", required = false) String category,
            @ToolParam(description = "品牌名称，如 Apple、华为、小米，可空", required = false) String brand,
            @ToolParam(description = "机型名称或处理器/规格关键词（如 骁龙、天玑），可空", required = false) String keyword,
            @ToolParam(description = "最低价格（元），可空", required = false) Integer minPrice,
            @ToolParam(description = "最高价格（元），可空", required = false) Integer maxPrice,
            @ToolParam(description = "排序字段：released（最新优先）或 priceValue（低价优先），可空", required = false) String sortBy,
            @ToolParam(description = "返回条数 1~6，默认 5", required = false) Integer limit) {
        DevicePageQueryDTO query = new DevicePageQueryDTO();
        if (category != null && !category.isBlank() && SlugValidator.isValidCategory(category.trim())) {
            query.setCategory(category.trim());
        }
        if (brand != null && !brand.isBlank()) {
            query.setBrand(brand.trim());
            query.setIncludeSubBrands(true);
        }
        if (keyword != null && !keyword.isBlank()) {
            query.setKeyword(keyword.trim());
        }
        if (minPrice != null && minPrice >= 0) {
            query.setMinPrice(BigDecimal.valueOf(minPrice));
        }
        if (maxPrice != null && maxPrice >= 0) {
            query.setMaxPrice(BigDecimal.valueOf(maxPrice));
        }
        String normalizedSort = sortBy == null ? "" : sortBy.trim();
        if ("priceValue".equalsIgnoreCase(normalizedSort) || "price_value".equalsIgnoreCase(normalizedSort)) {
            query.setOrderBy("priceValue");
            query.setIsAsc(true);
        } else {
            query.setOrderBy("released");
            query.setIsAsc(false);
        }
        query.setPageNum(1);
        query.setPageSize(limit == null ? 5 : Math.max(1, Math.min(6, limit)));

        PageVO<DeviceBriefVO> page = deviceService.searchDevicesForAi(query);
        List<Map<String, Object>> rows = new ArrayList<>();
        for (DeviceBriefVO item : page.getRecords()) {
            context.recordCard(toCard(item));
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", item.getId());
            row.put("slug", item.getSlug());
            row.put("name", item.getName());
            row.put("brand", item.getBrand());
            row.put("category", item.getCategory());
            row.put("released", item.getReleased());
            row.put("price", item.getPrice());
            row.put("priceValue", item.getPriceValue());
            row.put("specs", item.getSpecs());
            rows.add(row);
        }
        return rows;
    }

    @Tool(description = "按 slug 或机型名称查询单台设备的完整规格、多版本 SKU 报价、简介及关联芯片/搭载机型；包含影像、尺寸重量、防水、接口、续航充电等完整技术规格摘要；若名称存在歧义会返回候选清单供用户确认。")
    public Map<String, Object> getDeviceDetail(
            @ToolParam(description = "设备的 slug 或准确机型名称") String slugOrName) {
        ResolveResult resolved = resolveDevice(slugOrName);
        if (resolved.device() == null) {
            if (!resolved.ambiguousCandidates().isEmpty()) {
                return Map.of(
                        "found", false,
                        "ambiguous", true,
                        "message", "匹配到多台相近机型，请先让用户确认具体型号或改用精确 slug",
                        "candidates", toCandidateSummaries(resolved.ambiguousCandidates())
                );
            }
            return Map.of("found", false, "ambiguous", false, "message", "未找到匹配的在架设备");
        }
        DeviceDetailVO detail = deviceService.getAdminDetailById(resolved.device().getId());
        context.recordCard(new AiDeviceCardVO(
                detail.getId(), detail.getSlug(), detail.getName(), detail.getBrand(),
                detail.getCategory(), detail.getPrice(), detail.getImage()
        ));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("found", true);
        result.put("id", detail.getId());
        result.put("slug", detail.getSlug());
        result.put("name", detail.getName());
        result.put("brand", detail.getBrand());
        result.put("category", detail.getCategory());
        result.put("released", detail.getReleased());
        result.put("price", detail.getPrice());
        result.put("summary", detail.getSummary());
        result.put("specs", detail.getSpecs());
        result.put("skus", detail.getSkus());
        DeviceDetailSpecsVO detailSpecs = detail.getDetailSpecs();
        if (detailSpecs != null && detailSpecs.getSections() != null && !detailSpecs.getSections().isEmpty()) {
            String digest = buildDetailSpecsDigest(detailSpecs);
            if (!digest.isEmpty()) {
                result.put("detailSpecsDigest", digest);
                String sourceLabel = detailSpecs.getSourceLabel();
                result.put("detailSpecsSource", sourceLabel != null && !sourceLabel.isBlank()
                        ? sourceLabel : detailSpecs.getSourceType());
            }
        }
        if (detail.getRelatedChips() != null && !detail.getRelatedChips().isEmpty()) {
            result.put("relatedChips", detail.getRelatedChips().stream().map(this::toRelatedSummary).toList());
        }
        if (detail.getRelatedDevices() != null && !detail.getRelatedDevices().isEmpty()) {
            result.put("relatedDevices", detail.getRelatedDevices().stream().map(this::toRelatedSummary).toList());
        }
        return result;
    }

    /**
     * 将分组详细规格压缩为受控长度的大模型摘要：按外形、屏幕、影像、核心硬件、电池、网络接口的优先级
     * 选取条目，单条数值截断，总长度不超过 {@link #DETAIL_SPECS_DIGEST_MAX_CHARS} 字符。
     */
    private String buildDetailSpecsDigest(DeviceDetailSpecsVO detailSpecs) {
        record SpecEntry(int priority, int order, String sectionTitle, String label, String value) {
        }
        List<SpecEntry> entries = new ArrayList<>();
        int order = 0;
        for (DeviceSpecSectionVO section : detailSpecs.getSections()) {
            if (section == null || section.getTitle() == null || section.getTitle().isBlank()
                    || section.getItems() == null) {
                continue;
            }
            String sectionTitle = section.getTitle().trim();
            for (DeviceSpecItemVO item : section.getItems()) {
                if (item == null || item.getLabel() == null || item.getLabel().isBlank()
                        || item.getValue() == null || item.getValue().isBlank()) {
                    continue;
                }
                String label = item.getLabel().trim();
                entries.add(new SpecEntry(detailSpecsTopicPriority(sectionTitle + " " + label), order++,
                        sectionTitle, label, item.getValue().trim()));
            }
        }
        if (entries.isEmpty()) {
            return "";
        }
        entries.sort(Comparator.comparingInt(SpecEntry::priority).thenComparingInt(SpecEntry::order));
        StringBuilder digest = new StringBuilder();
        for (SpecEntry entry : entries) {
            String value = truncateDetailSpecValue(entry.value(), DETAIL_SPECS_VALUE_MAX_CHARS);
            String line = "【" + entry.sectionTitle() + "】" + entry.label() + "：" + value;
            int remaining = DETAIL_SPECS_DIGEST_MAX_CHARS - digest.length() - (digest.length() > 0 ? 1 : 0);
            if (remaining <= 0) {
                break;
            }
            if (line.length() > remaining) {
                // 当前条目放不下时保留可读前缀并收尾，确保总长度不突破硬上限。
                if (remaining >= 16) {
                    if (digest.length() > 0) {
                        digest.append('\n');
                    }
                    digest.append(prefixWithoutSplittingSurrogate(line, remaining - 1)).append('…');
                }
                break;
            }
            if (digest.length() > 0) {
                digest.append('\n');
            }
            digest.append(line);
        }
        return digest.toString();
    }

    private int detailSpecsTopicPriority(String text) {
        String normalized = text.toLowerCase(Locale.ROOT);
        for (int i = 0; i < DETAIL_SPECS_TOPIC_KEYWORDS.size(); i++) {
            if (normalized.contains(DETAIL_SPECS_TOPIC_KEYWORDS.get(i))) {
                return i;
            }
        }
        return DETAIL_SPECS_TOPIC_KEYWORDS.size();
    }

    private String truncateDetailSpecValue(String value, int maxChars) {
        if (value.length() <= maxChars) {
            return value;
        }
        return prefixWithoutSplittingSurrogate(value, maxChars - 1) + "…";
    }

    private String prefixWithoutSplittingSurrogate(String text, int maxChars) {
        int end = Math.min(maxChars, text.length());
        if (end > 0 && end < text.length() && Character.isHighSurrogate(text.charAt(end - 1))) {
            end--;
        }
        return text.substring(0, end);
    }

    @Tool(description = "查询全站或指定品类的热门机型（可空 category 表示全站）。结果明确区分真实热度排行（source=real_heat）与热度不足时的最新机型补齐（source=recent_release_fallback），回复时须如实区分。")
    public Map<String, Object> getHotDevices(
            @ToolParam(description = "品类标识，可空", required = false) String category,
            @ToolParam(description = "返回条数 1~6，默认 5", required = false) Integer limit) {
        String validCat = (category != null && SlugValidator.isValidCategory(category.trim())) ? category.trim() : null;
        int safeLimit = limit == null ? 5 : Math.max(1, Math.min(6, limit));
        List<DeviceService.HotDeviceItem> hotItems = deviceService.getHotDevicesWithSource(validCat, safeLimit);
        List<Map<String, Object>> list = new ArrayList<>();
        int realCount = 0;
        int fallbackCount = 0;
        for (DeviceService.HotDeviceItem entry : hotItems) {
            DeviceBriefVO item = entry.device();
            context.recordCard(toCard(item));
            if (entry.realHeat()) {
                realCount++;
            } else {
                fallbackCount++;
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("slug", item.getSlug());
            row.put("name", item.getName());
            row.put("brand", item.getBrand());
            row.put("category", item.getCategory());
            row.put("price", item.getPrice());
            row.put("source", entry.realHeat() ? "real_heat" : "recent_release_fallback");
            row.put("heatScore", entry.heatScore());
            list.add(row);
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("category", validCat == null ? "all" : validCat);
        payload.put("realHeatCount", realCount);
        payload.put("fallbackCount", fallbackCount);
        payload.put("note", fallbackCount > 0
                ? "部分条目来自按发布时间补齐的最新机型（source=recent_release_fallback），请仅将 source=real_heat 的机型表述为站内真实热门榜"
                : "全部条目均为站内真实热度榜统计结果");
        payload.put("items", list);
        return payload;
    }

    @Tool(description = "查询品牌关系及多级子品牌/历史归属信息，支持根品牌、二级品牌与三级子品牌（例如中兴 -> 努比亚 -> 红魔、小米 -> Redmi、华为 -> 荣耀）。")
    public Map<String, Object> getBrandInfo(@ToolParam(description = "品牌名称") String brandName) {
        if (brandName == null || brandName.isBlank()) {
            return Map.of("found", false, "message", "请提供品牌名称");
        }
        String target = brandName.trim();
        List<BrandTreeVO> tree = brandService.getBrandTree(null);
        BrandTreeVO matched = findBrandNodeRecursive(tree, target);
        if (matched == null) {
            matched = brandService.findBrandInfoByName(target);
        }
        if (matched == null) {
            return Map.of("found", false, "message", "未查询到该品牌信息");
        }
        List<String> directSubs = matched.getChildren() == null
                ? List.of()
                : matched.getChildren().stream().map(BrandTreeVO::getName).toList();
        List<String> allDescendants = new ArrayList<>();
        collectDescendantNames(matched.getChildren(), allDescendants);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("found", true);
        result.put("brand", matched.getName());
        result.put("level", matched.getLevel());
        if (matched.getParentName() != null && !matched.getParentName().isBlank()) {
            result.put("parentBrand", matched.getParentName());
        }
        if (matched.getRootName() != null && !matched.getRootName().isBlank()) {
            result.put("rootBrand", matched.getRootName());
        }
        if (matched.getRelationType() != null && !matched.getRelationType().isBlank()) {
            result.put("relationType", matched.getRelationType());
        }
        result.put("relationNote", matched.getRelationNote() == null ? "" : matched.getRelationNote());
        result.put("subBrands", directSubs);
        result.put("allDescendantBrands", allDescendants);
        result.put("deviceCount", matched.getDeviceCount() == null ? 0L : matched.getDeviceCount());
        return result;
    }

    @Tool(description = "在站内知识库（已发布评测/导购文章及站点功能说明）中检索相关信息。")
    public List<Map<String, Object>> searchSiteKnowledge(@ToolParam(description = "检索关键词或问题") String query) {
        List<AiKnowledgeService.KnowledgeHit> hits = knowledgeSearcher.apply(query, 4);
        List<Map<String, Object>> result = new ArrayList<>();
        for (AiKnowledgeService.KnowledgeHit hit : hits) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("title", hit.title());
            row.put("sourceType", hit.sourceType());
            row.put("url", hit.url());
            row.put("content", hit.content());
            result.add(row);
        }
        return result;
    }

    @Tool(description = "只读查询当前已登录用户本人的设备收藏列表（最多 10 条），无需传 userId。")
    public Map<String, Object> getMyFavorites() {
        if (!context.isAuthenticated()) {
            return Map.of("authenticated", false, "message", "USER_NOT_LOGGED_IN");
        }
        List<UserFavorite> favs = favoriteMapper.selectList(new LambdaQueryWrapper<UserFavorite>()
                .eq(UserFavorite::getUserId, context.currentUserId())
                .orderByDesc(UserFavorite::getCreatedAt)
                .last("LIMIT 10"));
        if (favs.isEmpty()) {
            return Map.of("authenticated", true, "count", 0, "devices", List.of());
        }
        List<Long> ids = favs.stream().map(UserFavorite::getDeviceId).toList();
        List<Device> devices = deviceMapper.selectByIds(ids);
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Device d : devices) {
            AiDeviceCardVO card = toCard(d);
            context.recordCard(card);
            rows.add(Map.of("slug", d.getSlug(), "name", d.getName(), "brand", d.getBrand(),
                    "price", d.getPrice() == null ? "暂无报价" : d.getPrice()));
        }
        return Map.of("authenticated", true, "count", rows.size(), "devices", rows);
    }

    @Tool(description = "只读查询当前已登录用户本人提交的参数纠错工单及审核进度（最多 10 条），无需传 userId。")
    public Map<String, Object> getMyCorrections() {
        if (!context.isAuthenticated()) {
            return Map.of("authenticated", false, "message", "USER_NOT_LOGGED_IN");
        }
        Page<CorrectionVO> page = correctionMapper.selectTickets(new Page<>(1, 10), context.currentUserId(), null, false);
        List<Map<String, Object>> rows = new ArrayList<>();
        for (CorrectionVO item : page.getRecords()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", item.getId());
            row.put("deviceName", item.getDeviceName());
            row.put("fieldKey", item.getFieldKey());
            row.put("status", item.getStatus());
            row.put("newValue", item.getNewValue());
            row.put("reason", item.getReason() == null ? "" : item.getReason());
            rows.add(row);
        }
        return Map.of("authenticated", true, "count", rows.size(), "tickets", rows);
    }

    @Tool(description = "为用户生成一张待确认操作卡片（绝不直接写库）。仅允许 actionType 为 FAVORITE_DEVICE、UNFAVORITE_DEVICE、ADD_TO_COMPARE、OPEN_CORRECTION、NAVIGATE_DEVICE。deviceSlugsOrNames 为逗号分隔的机型 slug 或准确名称；若存在未匹配、有歧义或超数量限制的目标会返回明确原因，不会静默丢弃。")
    public Map<String, Object> proposeUserAction(
            @ToolParam(description = "操作类型：FAVORITE_DEVICE / UNFAVORITE_DEVICE / ADD_TO_COMPARE / OPEN_CORRECTION / NAVIGATE_DEVICE") String actionType,
            @ToolParam(description = "目标机型的 slug 或准确名称，多台用英文逗号分隔") String deviceSlugsOrNames,
            @ToolParam(description = "简要说明为何建议此操作") String reason) {
        if (actionType == null || !ALLOWED_ACTIONS.contains(actionType.trim())) {
            return Map.of("accepted", false, "message", "该操作不在允许范围内，前台 AI 禁止执行敏感或管理操作");
        }
        String normalizedType = actionType.trim();
        if (deviceSlugsOrNames == null || deviceSlugsOrNames.isBlank()) {
            return Map.of("accepted", false, "message", "请提供具体目标机型");
        }

        List<String> requestedTokens = new ArrayList<>();
        for (String raw : deviceSlugsOrNames.split("[,，]")) {
            if (!raw.isBlank()) {
                requestedTokens.add(raw.trim());
            }
        }
        if (requestedTokens.isEmpty()) {
            return Map.of("accepted", false, "message", "请提供具体目标机型");
        }
        boolean isCompare = "ADD_TO_COMPARE".equals(normalizedType);
        if (!isCompare && requestedTokens.size() > 1) {
            return Map.of("accepted", false, "message", "该操作一次仅支持指定 1 台设备，请单独确认目标机型");
        }

        List<AiDeviceCardVO> resolved = new ArrayList<>();
        Set<Long> seenIds = new LinkedHashSet<>();
        List<String> unresolved = new ArrayList<>();
        Map<String, List<Map<String, Object>>> ambiguous = new LinkedHashMap<>();
        String compareCategory = null;

        for (String token : requestedTokens) {
            ResolveResult res = resolveDevice(token);
            if (res.device() == null) {
                if (!res.ambiguousCandidates().isEmpty()) {
                    ambiguous.put(token, toCandidateSummaries(res.ambiguousCandidates()));
                } else {
                    unresolved.add(token);
                }
                continue;
            }
            Device d = res.device();
            if (isCompare) {
                if (compareCategory == null) {
                    compareCategory = d.getCategory();
                } else if (!compareCategory.equals(d.getCategory())) {
                    return Map.of("accepted", false, "message", "参数对比仅支持同品类设备，请重新选择同品类机型");
                }
            }
            if (seenIds.add(d.getId())) {
                if (isCompare && resolved.size() >= 4) {
                    return Map.of("accepted", false, "message", "参数对比一次最多支持 4 台设备，请精简目标机型后重试");
                }
                resolved.add(toCard(d));
            }
        }

        if (!unresolved.isEmpty() || !ambiguous.isEmpty()) {
            Map<String, Object> rejected = new LinkedHashMap<>();
            rejected.put("accepted", false);
            rejected.put("message", !ambiguous.isEmpty()
                    ? "部分机型名称存在多个相近型号，请先请用户从候选机型中明确选择后再生成操作卡片"
                    : "存在未在站内设备库匹配到的机型，已取消生成操作卡片，请核对机型名称");
            if (!unresolved.isEmpty()) {
                rejected.put("unresolved", unresolved);
            }
            if (!ambiguous.isEmpty()) {
                rejected.put("ambiguousCandidates", ambiguous);
            }
            return rejected;
        }
        if (resolved.isEmpty()) {
            return Map.of("accepted", false, "message", "未在站内设备库匹配到指定机型，请核对机型名称");
        }

        for (AiDeviceCardVO card : resolved) {
            context.recordCard(card);
        }

        boolean requiresLogin = "FAVORITE_DEVICE".equals(normalizedType)
                || "UNFAVORITE_DEVICE".equals(normalizedType)
                || "OPEN_CORRECTION".equals(normalizedType);
        String title = buildActionTitle(normalizedType, resolved);
        String dedupKey = normalizedType + ":" + resolved.stream()
                .map(c -> String.valueOf(c.getId()))
                .reduce((a, b) -> a + "," + b)
                .orElse("");
        AiPendingActionVO proposal = new AiPendingActionVO(
                "act_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10),
                normalizedType,
                title,
                reason == null ? "" : reason.strip(),
                requiresLogin,
                resolved
        );
        AiToolContext.ActionRecordStatus recordStatus = context.recordActionWithStatus(dedupKey, proposal);
        if (recordStatus == AiToolContext.ActionRecordStatus.DUPLICATE) {
            return Map.of(
                    "accepted", false,
                    "reason", "duplicate",
                    "title", title,
                    "deviceCount", resolved.size(),
                    "note", "本轮已生成相同操作的待确认卡片，无需重复生成"
            );
        }
        if (recordStatus == AiToolContext.ActionRecordStatus.LIMIT_EXCEEDED) {
            return Map.of(
                    "accepted", false,
                    "reason", "limit_exceeded",
                    "title", title,
                    "deviceCount", resolved.size(),
                    "note", "单轮对话最多生成 3 张待确认操作卡片，本条未生成卡片"
            );
        }
        return Map.of(
                "accepted", true,
                "title", title,
                "deviceCount", resolved.size(),
                "note", "已生成待确认卡片，请提示用户在卡片上点击确认执行（执行后支持撤销）"
        );
    }

    /**
     * 设备解析优先级：精确 slug -> 精确全称 -> 去品牌精确匹配 -> 忽略空格精确匹配 -> 唯一模糊命中；
     * 若仍命中多台相近机型（如仅输入“iPhone”），返回候选列表交由模型请用户确认，避免错选。
     */
    private ResolveResult resolveDevice(String slugOrName) {
        if (slugOrName == null || slugOrName.isBlank()) {
            return new ResolveResult(null, List.of());
        }
        String text = slugOrName.trim();
        Device bySlug = deviceMapper.selectOne(new LambdaQueryWrapper<Device>()
                .eq(Device::getSlug, text)
                .last("LIMIT 1"));
        if (bySlug != null) {
            return new ResolveResult(bySlug, List.of());
        }
        Device exactName = deviceMapper.selectOne(new LambdaQueryWrapper<Device>()
                .eq(Device::getName, text)
                .last("LIMIT 1"));
        if (exactName != null) {
            return new ResolveResult(exactName, List.of());
        }

        String normalizedQuery = normalizeText(text);
        String compactQuery = normalizedQuery.replaceAll("[\\s\\u3000]+", "");

        List<Device> candidates = deviceMapper.selectList(new LambdaQueryWrapper<Device>()
                .and(q -> q.like(Device::getName, text)
                        .or().apply("REPLACE(REPLACE(name, ' ', ''), '　', '') LIKE CONCAT('%', {0}, '%')", compactQuery))
                .orderByDesc(Device::getReleased)
                .orderByDesc(Device::getId)
                .last("LIMIT 20"));
        if (candidates == null || candidates.isEmpty()) {
            return new ResolveResult(null, List.of());
        }

        List<Device> exactFullMatches = candidates.stream()
                .filter(d -> normalizeText(d.getName()).equals(normalizedQuery))
                .toList();
        if (exactFullMatches.size() == 1) {
            return new ResolveResult(exactFullMatches.get(0), List.of());
        }
        if (exactFullMatches.size() > 1) {
            return new ResolveResult(null, exactFullMatches.subList(0, Math.min(5, exactFullMatches.size())));
        }

        List<Device> strippedMatches = candidates.stream()
                .filter(d -> stripBrandPrefix(d.getName(), d.getBrand()).equals(normalizedQuery))
                .toList();
        if (strippedMatches.size() == 1) {
            return new ResolveResult(strippedMatches.get(0), List.of());
        }
        if (strippedMatches.size() > 1) {
            return new ResolveResult(null, strippedMatches.subList(0, Math.min(5, strippedMatches.size())));
        }

        List<Device> compactMatches = candidates.stream()
                .filter(d -> {
                    String compactFull = normalizeText(d.getName()).replace(" ", "");
                    String compactStripped = stripBrandPrefix(d.getName(), d.getBrand()).replace(" ", "");
                    return compactFull.equals(compactQuery) || compactStripped.equals(compactQuery);
                })
                .toList();
        if (compactMatches.size() == 1) {
            return new ResolveResult(compactMatches.get(0), List.of());
        }
        if (compactMatches.size() > 1) {
            return new ResolveResult(null, compactMatches.subList(0, Math.min(5, compactMatches.size())));
        }

        if (candidates.size() == 1) {
            return new ResolveResult(candidates.get(0), List.of());
        }
        return new ResolveResult(null, candidates.subList(0, Math.min(5, candidates.size())));
    }

    private String normalizeText(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    private String stripBrandPrefix(String fullName, String brand) {
        String normalizedName = normalizeText(fullName);
        String normalizedBrand = normalizeText(brand);
        if (normalizedBrand.isEmpty() || !normalizedName.startsWith(normalizedBrand)) {
            return normalizedName;
        }
        String remainder = normalizedName.substring(normalizedBrand.length()).trim();
        return remainder.isEmpty() ? normalizedName : remainder;
    }

    private BrandTreeVO findBrandNodeRecursive(List<BrandTreeVO> nodes, String targetName) {
        if (nodes == null || nodes.isEmpty()) {
            return null;
        }
        for (BrandTreeVO node : nodes) {
            if (node.getName() != null && targetName.equalsIgnoreCase(node.getName().trim())) {
                return node;
            }
            BrandTreeVO foundInChild = findBrandNodeRecursive(node.getChildren(), targetName);
            if (foundInChild != null) {
                return foundInChild;
            }
        }
        return null;
    }

    private void collectDescendantNames(List<BrandTreeVO> children, List<String> collector) {
        if (children == null || children.isEmpty()) {
            return;
        }
        for (BrandTreeVO child : children) {
            if (child.getName() != null && !child.getName().isBlank()) {
                collector.add(child.getName());
            }
            collectDescendantNames(child.getChildren(), collector);
        }
    }

    private List<Map<String, Object>> toCandidateSummaries(List<Device> candidates) {
        List<Map<String, Object>> list = new ArrayList<>(candidates.size());
        for (Device d : candidates) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("slug", d.getSlug());
            row.put("name", d.getName());
            row.put("brand", d.getBrand() == null ? "" : d.getBrand());
            row.put("category", d.getCategory() == null ? "" : d.getCategory());
            row.put("price", d.getPrice() == null ? "暂无报价" : d.getPrice());
            list.add(row);
        }
        return list;
    }

    private Map<String, Object> toRelatedSummary(DeviceBriefVO item) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("slug", item.getSlug());
        row.put("name", item.getName());
        row.put("brand", item.getBrand() == null ? "" : item.getBrand());
        row.put("category", item.getCategory() == null ? "" : item.getCategory());
        row.put("price", item.getPrice() == null ? "暂无报价" : item.getPrice());
        return row;
    }

    private AiDeviceCardVO toCard(DeviceBriefVO item) {
        return new AiDeviceCardVO(
                item.getId(),
                item.getSlug(),
                item.getName(),
                item.getBrand(),
                item.getCategory(),
                item.getPrice(),
                StorageUrlNormalizer.normalize(item.getImage())
        );
    }

    private AiDeviceCardVO toCard(Device d) {
        return new AiDeviceCardVO(
                d.getId(),
                d.getSlug(),
                d.getName(),
                d.getBrand(),
                d.getCategory(),
                d.getPrice(),
                StorageUrlNormalizer.normalize(d.getImage())
        );
    }

    private String buildActionTitle(String actionType, List<AiDeviceCardVO> devices) {
        String first = devices.get(0).getName();
        return switch (actionType) {
            case "FAVORITE_DEVICE" -> "收藏「" + first + "」";
            case "UNFAVORITE_DEVICE" -> "取消收藏「" + first + "」";
            case "ADD_TO_COMPARE" -> devices.size() == 1
                    ? "将「" + first + "」加入对比"
                    : "将 " + devices.size() + " 台设备加入对比";
            case "OPEN_CORRECTION" -> "打开「" + first + "」参数纠错";
            default -> "前往查看「" + first + "」";
        };
    }

}
