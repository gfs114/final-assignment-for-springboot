package com.example.backend.common;

public final class StorageUrlNormalizer {

    private StorageUrlNormalizer() {
    }

    public static String normalize(String path) {
        if (path == null) {
            return null;
        }
        String trimmed = path.trim();
        if (trimmed.isEmpty()) {
            return "";
        }
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://") || trimmed.startsWith("/")) {
            return trimmed;
        }
        return "/" + trimmed;
    }

}
