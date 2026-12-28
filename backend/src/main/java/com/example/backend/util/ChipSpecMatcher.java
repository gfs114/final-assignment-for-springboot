package com.example.backend.util;

import com.example.backend.entity.Device;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 芯片与整机规格双向匹配及芯片基础特征提取工具，供设备详情关联与芯片图谱聚合共享，确保全站口径一致。
 */
public final class ChipSpecMatcher {

    private static final Pattern NM_PATTERN = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*nm(?![a-zA-Z])", Pattern.CASE_INSENSITIVE);
    private static final Pattern FOUNDRY_NODE_PATTERN = Pattern.compile("\\b(?:N([2-7])[A-Z0-9]*|([2-7])N[A-Z0-9]*)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern FREQ_PATTERN = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*(GHz|MHz)", Pattern.CASE_INSENSITIVE);
    private static final Pattern YEAR_PATTERN = Pattern.compile("(20\\d{2})");

    private ChipSpecMatcher() {
    }

    /** 提取设备核心规格中与处理器、芯片、显卡相关的文本并规范化，用于词界精确匹配。 */
    public static String extractChipSpecText(Map<String, String> specs) {
        if (specs == null || specs.isEmpty()) {
            return "";
        }
        StringBuilder builder = new StringBuilder();
        for (Map.Entry<String, String> entry : specs.entrySet()) {
            String key = entry.getKey();
            String val = entry.getValue();
            if (key == null || val == null || val.isBlank()) {
                continue;
            }
            String lowerKey = key.toLowerCase(Locale.ROOT);
            if (lowerKey.contains("处理器") || lowerKey.contains("芯片") || lowerKey.contains("cpu")
                    || lowerKey.contains("soc") || lowerKey.contains("显卡") || lowerKey.contains("gpu")) {
                builder.append(' ').append(val);
            }
        }
        return normalizeMatchText(builder.toString());
    }

    /**
     * 在规范化规格文本中按词界与最长非重叠 span 匹配候选芯片，避免 Apple A18 Pro 误匹配 Apple A18。
     */
    public static List<Device> matchChipsInSpecText(String normalizedSpecText, List<Device> candidates) {
        if (normalizedSpecText == null || normalizedSpecText.isBlank() || candidates == null || candidates.isEmpty()) {
            return List.of();
        }
        record ChipSpan(Device chip, int start, int end, int nameLen) {}

        List<ChipSpan> hits = new ArrayList<>();
        for (Device chip : candidates) {
            if (chip == null || chip.getName() == null || chip.getName().isBlank()) {
                continue;
            }
            String fullName = normalizeMatchText(chip.getName());
            int[] span = findTokenBoundarySpan(normalizedSpecText, fullName);
            if (span == null) {
                String shortName = normalizeMatchText(stripBrandPrefix(chip.getName(), chip.getBrand()));
                if (shortName.length() >= 4) {
                    span = findTokenBoundarySpan(normalizedSpecText, shortName);
                }
            }
            if (span != null) {
                hits.add(new ChipSpan(chip, span[0], span[1], fullName.length()));
            }
        }
        hits.sort(Comparator.comparingInt((ChipSpan s) -> s.end() - s.start()).reversed()
                .thenComparing(Comparator.comparingInt(ChipSpan::nameLen).reversed()));

        List<int[]> acceptedSpans = new ArrayList<>();
        List<Device> selected = new ArrayList<>();
        for (ChipSpan hit : hits) {
            boolean overlaps = false;
            for (int[] used : acceptedSpans) {
                if (hit.start() < used[1] && hit.end() > used[0]) {
                    overlaps = true;
                    break;
                }
            }
            if (!overlaps) {
                acceptedSpans.add(new int[]{hit.start(), hit.end()});
                selected.add(hit.chip());
            }
        }
        return selected;
    }

    public static String normalizeMatchText(String text) {
        if (text == null) {
            return "";
        }
        return text.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
    }

    public static String stripBrandPrefix(String name, String brand) {
        if (name == null) {
            return "";
        }
        if (brand != null && !brand.isBlank() && name.startsWith(brand)) {
            return name.substring(brand.length()).trim();
        }
        return name.trim();
    }

    /** 从芯片规格提取最小制程工艺数值（单位 nm），支持 2nm/3nm 与 N2/N3B/4N 等晶圆代号。 */
    public static Double extractProcessNm(Map<String, String> specs) {
        if (specs == null || specs.isEmpty()) {
            return null;
        }
        String combined = joinSpecValues(specs);
        Double best = null;
        Matcher m = NM_PATTERN.matcher(combined);
        while (m.find()) {
            double val = Double.parseDouble(m.group(1));
            if (val >= 1.0 && val <= 65.0 && (best == null || val < best)) {
                best = val;
            }
        }
        if (best != null) {
            return best;
        }
        Matcher foundry = FOUNDRY_NODE_PATTERN.matcher(combined);
        while (foundry.find()) {
            String digits = foundry.group(1) != null ? foundry.group(1) : foundry.group(2);
            if (digits != null) {
                double val = Double.parseDouble(digits);
                if (best == null || val < best) {
                    best = val;
                }
            }
        }
        return best;
    }

    public static String formatProcessNode(Double nm) {
        if (nm == null) {
            return "未知制程";
        }
        if (Math.abs(nm - Math.rint(nm)) < 0.01) {
            return ((int) Math.rint(nm)) + "nm";
        }
        return String.format(Locale.ROOT, "%.1fnm", nm);
    }

    /** 提取芯片最高主频展示文本（如 4.80GHz / 2572MHz）。 */
    public static String extractMaxFreqText(Map<String, String> specs) {
        if (specs == null || specs.isEmpty()) {
            return "";
        }
        String combined = joinSpecValues(specs);
        Matcher m = FREQ_PATTERN.matcher(combined);
        double bestMhz = -1;
        String bestText = "";
        while (m.find()) {
            double num = Double.parseDouble(m.group(1));
            String unit = m.group(2);
            double mhz = "ghz".equalsIgnoreCase(unit) ? num * 1000.0 : num;
            if (mhz > bestMhz) {
                bestMhz = mhz;
                bestText = m.group(1) + ("ghz".equalsIgnoreCase(unit) ? "GHz" : "MHz");
            }
        }
        return bestText;
    }

    public static String extractCoreSummary(Map<String, String> specs) {
        if (specs == null || specs.isEmpty()) {
            return "";
        }
        for (String key : List.of("核心/线程", "CPU", "核心规模", "显存")) {
            String val = specs.get(key);
            if (val != null && !val.isBlank()) {
                return val.trim();
            }
        }
        return specs.values().stream().filter(v -> v != null && !v.isBlank()).findFirst().orElse("");
    }

    public static String extractArchitecture(Map<String, String> specs) {
        if (specs == null || specs.isEmpty()) {
            return "";
        }
        for (String key : List.of("架构/制程", "形态/架构", "制程", "GPU")) {
            String val = specs.get(key);
            if (val != null && !val.isBlank()) {
                return val.trim();
            }
        }
        return "";
    }

    public static String extractReleaseYear(String released) {
        if (released == null || released.isBlank()) {
            return "未知";
        }
        Matcher m = YEAR_PATTERN.matcher(released);
        return m.find() ? m.group(1) : "未知";
    }

    private static String joinSpecValues(Map<String, String> specs) {
        StringBuilder sb = new StringBuilder();
        for (String v : specs.values()) {
            if (v != null && !v.isBlank()) {
                sb.append(' ').append(v);
            }
        }
        return sb.toString();
    }

    private static int[] findTokenBoundarySpan(String haystack, String needle) {
        String compact = needle.replace(" ", "");
        if (compact.isEmpty()) {
            return null;
        }
        for (int start = haystack.indexOf(compact.charAt(0)); start >= 0;
             start = haystack.indexOf(compact.charAt(0), start + 1)) {
            if (start > 0 && isAsciiAlphaNum(haystack.charAt(start - 1)) && isAsciiAlphaNum(compact.charAt(0))) {
                continue;
            }
            int end = start;
            int matched = 0;
            while (end < haystack.length() && matched < compact.length()) {
                char current = haystack.charAt(end);
                if (current != ' ') {
                    if (current != compact.charAt(matched)) {
                        break;
                    }
                    matched++;
                }
                end++;
            }
            if (matched == compact.length() && (end == haystack.length()
                    || !isAsciiAlphaNum(haystack.charAt(end)) || !isAsciiAlphaNum(compact.charAt(matched - 1)))) {
                return new int[]{start, end};
            }
        }
        return null;
    }

    private static boolean isAsciiAlphaNum(char ch) {
        return (ch >= 'a' && ch <= 'z') || (ch >= '0' && ch <= '9');
    }

}
