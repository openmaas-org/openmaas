/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.app.support;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 权限目录（模块 → 操作）。
 *
 * <p>分层：app/support。供前端权限矩阵勾选，与角色 permissions JSON 对齐。</p>
 */
public final class PermissionCatalog {

    private static final Map<String, List<String>> MODULES = new LinkedHashMap<>();

    static {
        MODULES.put("tenant", List.of("read", "update", "delete"));
        MODULES.put("user", List.of("create", "read", "update", "delete"));
        MODULES.put("training", List.of("create", "read", "update", "pause", "delete"));
        MODULES.put("inference", List.of("create", "read", "update", "wake", "release", "delete"));
        MODULES.put("imagegen", List.of("create", "read", "update", "delete"));
        MODULES.put("gpu", List.of("read", "release"));
        MODULES.put("quota", List.of("read", "update"));
        MODULES.put("dataset", List.of("upload", "read", "delete"));
        MODULES.put("assistant", List.of("call", "read_history", "delete_history"));
        MODULES.put("node", List.of("create", "read", "update", "delete"));
    }

    private PermissionCatalog() {
    }

    /** 模块 → 操作。 */
    public static Map<String, List<String>> modules() {
        return MODULES;
    }
}
