package com.example.backend.util;

import com.example.backend.vo.DeviceDetailSpecsVO;
import com.example.backend.vo.DeviceDetailVO;
import com.example.backend.vo.DeviceSkuVO;
import com.example.backend.vo.DeviceSpecItemVO;
import com.example.backend.vo.DeviceSpecSectionVO;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 硬件参数多度量衡提取工具：统一解析电池、快充、重量、厚度、屏幕刷新率、内存/存储上限及发布时间，
 * 供对比规则评分与换机体检跨代量化引擎使用。
 */
public final class DeviceMetricParser {

    private static final Pattern MAH_PATTERN = Pattern.compile("(\\d+(?:,\\d{3})*(?:\\.\\d+)?)\\s*mAh", Pattern.CASE_INSENSITIVE);
    private static final Pattern WH_PATTERN = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*Wh", Pattern.CASE_INSENSITIVE);
    private static final Pattern HOUR_PATTERN = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*(?:小时|h)(?![a-zA-Z])", Pattern.CASE_INSENSITIVE);
    private static final Pattern WATT_PATTERN = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*(?:W|瓦)(?![a-zA-Z])", Pattern.CASE_INSENSITIVE);
    private static final Pattern WEIGHT_PATTERN = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*(kg|千克|公斤|g|克)(?![a-zA-Z])", Pattern.CASE_INSENSITIVE);
    private static final Pattern THICKNESS_PATTERN = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*(mm|毫米|cm|厘米)(?![a-zA-Z])", Pattern.CASE_INSENSITIVE);
    private static final Pattern HZ_PATTERN = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*Hz(?![a-zA-Z])", Pattern.CASE_INSENSITIVE);
    private static final Pattern CAPACITY_PATTERN = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*(TB|GB)(?![a-zA-Z])", Pattern.CASE_INSENSITIVE);
    private static final Pattern FREQ_PATTERN = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*(GHz|MHz)", Pattern.CASE_INSENSITIVE);
    private static final Pattern RELEASE_YM_PATTERN = Pattern.compile("(20\\d{2})(?:[-/.年](\\d{1,2}))?");
    private static final Pattern CAMERA_MP_PATTERN = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*(亿像素|万像素|MP)", Pattern.CASE_INSENSITIVE);

    private DeviceMetricParser() {
    }

    public record MetricValue(double value, String unit, String display) {
    }

    /** 汇总单台设备所有可用于规则评分与换机对比的标准化指标。 */
    public record DeviceMetrics(
            MetricValue battery,
            MetricValue chargingWatt,
            MetricValue weightGrams,
            MetricValue thicknessMm,
            MetricValue refreshRateHz,
            MetricValue maxRamGb,
            MetricValue maxStorageGb,
            MetricValue cameraMp,
            MetricValue chipProcessNm,
            MetricValue chipFreqMhz,
            Integer releaseEpochMonths,
            BigDecimal lowestPrice
    ) {
    }

    public static DeviceMetrics extract(DeviceDetailVO detail) {
        if (detail == null) {
            return new DeviceMetrics(null, null, null, null, null, null, null, null, null, null, null, null);
        }
        Map<String, String> allFields = collectFields(detail);

        MetricValue battery = extractBattery(allFields);
        MetricValue charging = extractChargingWatt(allFields);
        MetricValue weight = extractWeight(allFields);
        MetricValue thickness = extractThickness(allFields);
        MetricValue refreshHz = extractRefreshHz(allFields);
        MetricValue[] ramAndStorage = extractRamAndStorage(detail, allFields);
        MetricValue cameraMp = extractCameraMp(allFields);
        MetricValue chipNm = extractChipNm(allFields);
        MetricValue chipFreq = extractChipFreq(allFields);
        Integer releaseMonths = parseReleaseEpochMonths(detail.getReleased());
        BigDecimal lowestPrice = resolveLowestPrice(detail);

        return new DeviceMetrics(
                battery, charging, weight, thickness, refreshHz,
                ramAndStorage[0], ramAndStorage[1], cameraMp,
                chipNm, chipFreq, releaseMonths, lowestPrice
        );
    }

    public static Integer parseReleaseEpochMonths(String released) {
        if (released == null || released.isBlank()) {
            return null;
        }
        Matcher m = RELEASE_YM_PATTERN.matcher(released);
        if (!m.find()) {
            return null;
        }
        int year = Integer.parseInt(m.group(1));
        int month = m.group(2) != null ? Math.max(1, Math.min(12, Integer.parseInt(m.group(2)))) : 6;
        return year * 12 + (month - 1);
    }

    public static String formatReleaseGap(Integer fromMonths, Integer toMonths) {
        if (fromMonths == null || toMonths == null) {
            return "发布时间跨度未知";
        }
        int diff = toMonths - fromMonths;
        if (diff == 0) {
            return "同期发布";
        }
        boolean reverse = diff < 0;
        int abs = Math.abs(diff);
        int years = abs / 12;
        int months = abs % 12;
        StringBuilder span = new StringBuilder();
        if (years > 0) {
            span.append(years).append(" 年");
        }
        if (months > 0) {
            if (span.length() > 0) {
                span.append(' ');
            }
            span.append(months).append(" 个月");
        }
        return reverse ? "反向对比（新机早于旧机 " + span + "）" : "跨越 " + span;
    }

    private static Map<String, String> collectFields(DeviceDetailVO detail) {
        Map<String, String> map = new LinkedHashMap<>();
        if (detail.getSpecs() != null) {
            for (Map.Entry<String, String> entry : detail.getSpecs().entrySet()) {
                if (entry.getKey() != null && entry.getValue() != null && !entry.getValue().isBlank()) {
                    map.put(entry.getKey().trim(), entry.getValue().trim());
                }
            }
        }
        DeviceDetailSpecsVO detailSpecs = detail.getDetailSpecs();
        if (detailSpecs != null && detailSpecs.getSections() != null) {
            for (DeviceSpecSectionVO section : detailSpecs.getSections()) {
                if (section == null || section.getItems() == null) {
                    continue;
                }
                String secTitle = section.getTitle() == null ? "" : section.getTitle().trim();
                for (DeviceSpecItemVO item : section.getItems()) {
                    if (item == null || item.getLabel() == null || item.getValue() == null || item.getValue().isBlank()) {
                        continue;
                    }
                    String key = (secTitle.isEmpty() ? "" : secTitle + "::") + item.getLabel().trim();
                    map.putIfAbsent(key, item.getValue().trim());
                }
            }
        }
        return map;
    }

    private static MetricValue extractBattery(Map<String, String> fields) {
        Double bestMah = null;
        Double bestWh = null;
        Double bestHours = null;
        for (Map.Entry<String, String> e : fields.entrySet()) {
            if (!e.getKey().matches(".*(电池|电量|续航|电源).*")) {
                continue;
            }
            String val = e.getValue();
            Matcher mMah = MAH_PATTERN.matcher(val);
            while (mMah.find()) {
                double n = parseNum(mMah.group(1));
                if (n >= 20 && n <= 100000 && (bestMah == null || n > bestMah)) {
                    bestMah = n;
                }
            }
            Matcher mWh = WH_PATTERN.matcher(val);
            while (mWh.find()) {
                double n = parseNum(mWh.group(1));
                if (n >= 1 && n <= 500 && (bestWh == null || n > bestWh)) {
                    bestWh = n;
                }
            }
            Matcher mH = HOUR_PATTERN.matcher(val);
            while (mH.find()) {
                double n = parseNum(mH.group(1));
                if (n >= 1 && n <= 500 && (bestHours == null || n > bestHours)) {
                    bestHours = n;
                }
            }
        }
        if (bestMah != null) {
            return new MetricValue(bestMah, "mAh", formatNumber(bestMah) + "mAh");
        }
        if (bestWh != null) {
            return new MetricValue(bestWh, "Wh", formatNumber(bestWh) + "Wh");
        }
        if (bestHours != null) {
            return new MetricValue(bestHours, "小时", formatNumber(bestHours) + " 小时");
        }
        return null;
    }

    private static MetricValue extractChargingWatt(Map<String, String> fields) {
        Double best = null;
        for (Map.Entry<String, String> e : fields.entrySet()) {
            if (!e.getKey().matches(".*(电池|充电|快充|电源).*")) {
                continue;
            }
            Matcher m = WATT_PATTERN.matcher(e.getValue());
            while (m.find()) {
                double n = parseNum(m.group(1));
                if (n >= 5 && n <= 350 && (best == null || n > best)) {
                    best = n;
                }
            }
        }
        return best != null ? new MetricValue(best, "W", formatNumber(best) + "W") : null;
    }

    private static MetricValue extractWeight(Map<String, String> fields) {
        Double best = null;
        for (Map.Entry<String, String> e : fields.entrySet()) {
            if (!e.getKey().matches(".*(重量|机重|净重|尺寸|外形|外观).*")) {
                continue;
            }
            Matcher m = WEIGHT_PATTERN.matcher(e.getValue());
            while (m.find()) {
                double n = parseNum(m.group(1));
                String u = m.group(2).toLowerCase(Locale.ROOT);
                double grams = ("kg".equals(u) || "千克".equals(u) || "公斤".equals(u)) ? n * 1000.0 : n;
                if (grams >= 2 && grams <= 15000 && (best == null || grams < best)) {
                    best = grams;
                }
            }
        }
        if (best == null) {
            return null;
        }
        String disp = best >= 1000.0
                ? String.format(Locale.ROOT, "%.2fkg", best / 1000.0)
                : formatNumber(best) + "g";
        return new MetricValue(best, "g", disp);
    }

    private static MetricValue extractThickness(Map<String, String> fields) {
        Double best = null;
        for (Map.Entry<String, String> e : fields.entrySet()) {
            String key = e.getKey();
            if (!key.matches(".*(厚度|机厚|尺寸与重量|尺寸|机身尺寸).*")) {
                continue;
            }
            String text = e.getValue();
            // 若在综合尺寸文本中，优先匹配明确标注“厚/高(笔记本)”的片段；纯厚度字段直接解析。
            if (!key.contains("厚度") && !key.contains("机厚")) {
                Matcher labeled = Pattern.compile("(?:厚度?|机身厚|折叠态厚|展开态厚|高度)[:：\\s约]*(\\d+(?:\\.\\d+)?)\\s*(mm|毫米|cm|厘米)", Pattern.CASE_INSENSITIVE).matcher(text);
                while (labeled.find()) {
                    double n = parseNum(labeled.group(1));
                    String u = labeled.group(2).toLowerCase(Locale.ROOT);
                    double mm = ("cm".equals(u) || "厘米".equals(u)) ? n * 10.0 : n;
                    if (mm >= 2.0 && mm <= 45.0 && (best == null || mm < best)) {
                        best = mm;
                    }
                }
                continue;
            }
            Matcher m = THICKNESS_PATTERN.matcher(text);
            while (m.find()) {
                double n = parseNum(m.group(1));
                String u = m.group(2).toLowerCase(Locale.ROOT);
                double mm = ("cm".equals(u) || "厘米".equals(u)) ? n * 10.0 : n;
                if (mm >= 2.0 && mm <= 45.0 && (best == null || mm < best)) {
                    best = mm;
                }
            }
        }
        return best != null ? new MetricValue(best, "mm", formatNumber(best) + "mm") : null;
    }

    private static MetricValue extractRefreshHz(Map<String, String> fields) {
        Double best = null;
        for (Map.Entry<String, String> e : fields.entrySet()) {
            if (!e.getKey().matches(".*(屏幕|显示|刷新率).*")) {
                continue;
            }
            Matcher m = HZ_PATTERN.matcher(e.getValue());
            while (m.find()) {
                double n = parseNum(m.group(1));
                if (n >= 30 && n <= 360 && (best == null || n > best)) {
                    best = n;
                }
            }
        }
        return best != null ? new MetricValue(best, "Hz", formatNumber(best) + "Hz") : null;
    }

    private static MetricValue[] extractRamAndStorage(DeviceDetailVO detail, Map<String, String> fields) {
        Double maxRam = null;
        Double maxStorage = null;
        // 优先从结构化 SKU 读取精确 RAM / ROM 上限
        if (detail.getSkus() != null) {
            for (DeviceSkuVO sku : detail.getSkus()) {
                if (sku == null) {
                    continue;
                }
                Double r = parseMaxGb(sku.getRam());
                if (r != null && r <= 256 && (maxRam == null || r > maxRam)) {
                    maxRam = r;
                }
                Double s = parseMaxGb(sku.getRom());
                if (s != null && s >= 32 && (maxStorage == null || s > maxStorage)) {
                    maxStorage = s;
                }
            }
        }
        for (Map.Entry<String, String> e : fields.entrySet()) {
            String key = e.getKey();
            if (!key.matches(".*(内存|存储|RAM|ROM|硬盘|闪存|显存).*")) {
                continue;
            }
            List<Double> vals = collectAllGb(e.getValue());
            if (vals.isEmpty()) {
                continue;
            }
            if (key.contains("内存") && key.contains("存储")) {
                for (double gb : vals) {
                    if (gb <= 64) {
                        if (maxRam == null || gb > maxRam) {
                            maxRam = gb;
                        }
                    } else if (maxStorage == null || gb > maxStorage) {
                        maxStorage = gb;
                    }
                }
            } else if (key.matches(".*(存储|ROM|硬盘|闪存).*")) {
                for (double gb : vals) {
                    if (maxStorage == null || gb > maxStorage) {
                        maxStorage = gb;
                    }
                }
            } else {
                for (double gb : vals) {
                    if (maxRam == null || gb > maxRam) {
                        maxRam = gb;
                    }
                }
            }
        }
        MetricValue ramVal = maxRam != null ? new MetricValue(maxRam, "GB", formatCapacity(maxRam)) : null;
        MetricValue storageVal = maxStorage != null ? new MetricValue(maxStorage, "GB", formatCapacity(maxStorage)) : null;
        return new MetricValue[]{ramVal, storageVal};
    }

    private static MetricValue extractCameraMp(Map<String, String> fields) {
        Double best = null;
        for (Map.Entry<String, String> e : fields.entrySet()) {
            if (!e.getKey().matches(".*(影像|摄像|相机|主摄|后置|像素).*")) {
                continue;
            }
            Matcher m = CAMERA_MP_PATTERN.matcher(e.getValue());
            while (m.find()) {
                double n = parseNum(m.group(1));
                String u = m.group(2).toLowerCase(Locale.ROOT);
                double mp;
                if ("亿像素".equals(u)) {
                    mp = n * 100.0;
                } else if ("万像素".equals(u)) {
                    mp = n / 100.0;
                } else {
                    mp = n;
                }
                if (mp >= 2 && mp <= 500 && (best == null || mp > best)) {
                    best = mp;
                }
            }
        }
        return best != null ? new MetricValue(best, "MP", formatNumber(best) + "MP") : null;
    }

    private static MetricValue extractChipNm(Map<String, String> fields) {
        Double nm = ChipSpecMatcher.extractProcessNm(fields);
        return nm != null ? new MetricValue(nm, "nm", ChipSpecMatcher.formatProcessNode(nm)) : null;
    }

    private static MetricValue extractChipFreq(Map<String, String> fields) {
        Double bestMhz = null;
        for (Map.Entry<String, String> e : fields.entrySet()) {
            if (!e.getKey().matches(".*(CPU|频率|主频|核心|处理器).*")) {
                continue;
            }
            Matcher m = FREQ_PATTERN.matcher(e.getValue());
            while (m.find()) {
                double n = parseNum(m.group(1));
                double mhz = "ghz".equalsIgnoreCase(m.group(2)) ? n * 1000.0 : n;
                if (mhz >= 500 && mhz <= 10000 && (bestMhz == null || mhz > bestMhz)) {
                    bestMhz = mhz;
                }
            }
        }
        if (bestMhz == null) {
            return null;
        }
        String display = bestMhz >= 1000.0
                ? String.format(Locale.ROOT, "%.2fGHz", bestMhz / 1000.0)
                : formatNumber(bestMhz) + "MHz";
        return new MetricValue(bestMhz, "MHz", display);
    }

    private static BigDecimal resolveLowestPrice(DeviceDetailVO detail) {
        BigDecimal best = detail.getPriceValue();
        if (detail.getSkus() != null) {
            for (DeviceSkuVO sku : detail.getSkus()) {
                if (sku != null && sku.getPriceValue() != null && sku.getPriceValue().compareTo(BigDecimal.ZERO) > 0) {
                    if (best == null || sku.getPriceValue().compareTo(best) < 0) {
                        best = sku.getPriceValue();
                    }
                }
            }
        }
        return best;
    }

    private static Double parseMaxGb(String text) {
        List<Double> vals = collectAllGb(text);
        if (vals.isEmpty()) {
            return null;
        }
        return vals.stream().max(Double::compareTo).orElse(null);
    }

    private static List<Double> collectAllGb(String text) {
        List<Double> list = new ArrayList<>();
        if (text == null || text.isBlank()) {
            return list;
        }
        Matcher m = CAPACITY_PATTERN.matcher(text);
        while (m.find()) {
            double n = parseNum(m.group(1));
            double gb = "tb".equalsIgnoreCase(m.group(2)) ? n * 1024.0 : n;
            if (gb > 0 && gb <= 65536) {
                list.add(gb);
            }
        }
        return list;
    }

    private static double parseNum(String raw) {
        return Double.parseDouble(raw.replace(",", ""));
    }

    public static String formatNumber(double value) {
        if (Math.abs(value - Math.rint(value)) < 0.01) {
            return String.valueOf((long) Math.rint(value));
        }
        return String.format(Locale.ROOT, "%.1f", value);
    }

    public static String formatCapacity(double gb) {
        if (gb >= 1024.0 && gb % 1024.0 < 0.1) {
            return ((long) Math.rint(gb / 1024.0)) + "TB";
        }
        return formatNumber(gb) + "GB";
    }

}
