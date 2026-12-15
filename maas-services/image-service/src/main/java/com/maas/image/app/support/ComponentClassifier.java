/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.support;

import java.util.Locale;
import java.util.Map;

/** 构件生态/分类判定（基于 purl 或 trivy Class）。 */
public final class ComponentClassifier {

    private static final Map<String, String> ECOSYSTEM_ALIAS = Map.of(
            "pypi", "python", "npm", "node", "maven", "java", "golang", "go",
            "cargo", "rust", "gem", "ruby", "nuget", "dotnet");

    private ComponentClassifier() {
    }

    /**
     * 判定生态系统与分类。
     *
     * @param purl 包标识（可空）
     * @param source trivy 来源（可空）
     * @return [ecosystem, category]
     */
    public static String[] classify(String purl, String source) {
        if (purl != null && purl.startsWith("pkg:")) {
            int slash = purl.indexOf('/');
            if (slash > 4) {
                String type = purl.substring(4, slash).toLowerCase(Locale.ROOT);
                return new String[]{ECOSYSTEM_ALIAS.getOrDefault(type, type), categoryOf(type)};
            }
        }
        if (source != null && !source.isBlank()) {
            String s = source.toLowerCase(Locale.ROOT);
            if (s.contains("os") || s.contains("deb") || s.contains("apk") || s.contains("rpm")) {
                return new String[]{"deb", "os"};
            }
            if (s.contains("lang") || s.contains("python") || s.contains("pip")) {
                return new String[]{"python", "language"};
            }
        }
        return new String[]{"other", "application"};
    }

    private static String categoryOf(String type) {
        return switch (type) {
            case "deb", "apk", "rpm" -> "os";
            case "pypi", "npm", "maven", "golang", "cargo", "gem", "nuget" -> "language";
            default -> "application";
        };
    }
}
