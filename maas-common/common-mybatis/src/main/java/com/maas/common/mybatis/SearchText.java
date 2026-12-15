/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.common.mybatis;

/**
 * 用户搜索关键词处理。
 *
 * <p>统一 trim、空值、最大长度与 LIKE 通配符转义；SQL 侧使用 ILIKE 实现大小写不敏感。</p>
 */
public final class SearchText {

    /** 关键词最大长度。 */
    private static final int MAX_LENGTH = 200;

    private SearchText() {
    }

    /**
     * 生成包含匹配的 LIKE 参数。
     *
     * @param raw 原始关键词
     * @return 形如 %keyword%；空关键词返回 null
     */
    public static String contains(String raw) {
        if (raw == null) {
            return null;
        }
        String value = raw.trim();
        if (value.isEmpty()) {
            return null;
        }
        if (value.length() > MAX_LENGTH) {
            value = value.substring(0, MAX_LENGTH);
        }
        value = value.replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
        return "%" + value + "%";
    }
}
