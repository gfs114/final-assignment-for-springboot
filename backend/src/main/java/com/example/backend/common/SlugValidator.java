package com.example.backend.common;

import com.example.backend.exception.BusinessException;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

public final class SlugValidator {

    private static final Pattern SLUG_PATTERN = Pattern.compile("^[a-z0-9-]+$");
    private static final Set<String> RESERVED_SLUGS = Set.of("hot", "compare", "page", "stats", "id");
    private static final Map<String, String> CATEGORY_LABELS = new LinkedHashMap<>();

    static {
        CATEGORY_LABELS.put("phones", "手机");
        CATEGORY_LABELS.put("tablets", "平板电脑");
        CATEGORY_LABELS.put("laptops", "电脑");
        CATEGORY_LABELS.put("headphones", "耳机");
        CATEGORY_LABELS.put("mobile-socs", "手机处理器");
        CATEGORY_LABELS.put("cpus", "电脑处理器");
        CATEGORY_LABELS.put("gpus", "显卡");
    }

    private SlugValidator() {
    }

    public static void validateSlug(String slug) {
        if (slug == null || slug.isBlank() || !SLUG_PATTERN.matcher(slug).matches()) {
            throw new BusinessException(400, "设备 slug 仅允许小写字母、数字和连字符");
        }
        if (RESERVED_SLUGS.contains(slug)) {
            throw new BusinessException(400, "设备 slug 不能使用系统保留词: " + slug);
        }
    }

    public static void validateCategory(String category) {
        if (category == null || !CATEGORY_LABELS.containsKey(category)) {
            throw new BusinessException(400, "不支持的设备品类: " + category);
        }
    }

    public static boolean isValidCategory(String category) {
        return category != null && CATEGORY_LABELS.containsKey(category);
    }

    public static Map<String, String> categoryLabels() {
        return CATEGORY_LABELS;
    }

    public static String categoryLabel(String category) {
        return CATEGORY_LABELS.getOrDefault(category, category);
    }

}
