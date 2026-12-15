/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.app.support;

import java.util.Map;

/**
 * 内置角色权限预置（JSON）。
 *
 * <p>分层：app/support。与 V4 迁移回填保持一致。</p>
 */
public final class PermissionPresets {

    /** 全部权限。 */
    public static final String ALL = "{\"*\":[\"*\"]}";

    private static final Map<String, String> PRESETS = Map.of(
            "PLATFORM_ADMIN", ALL,
            "TENANT_ADMIN", "{\"tenant\":[\"read\",\"update\"],\"user\":[\"create\",\"read\","
                    + "\"update\",\"delete\"],\"training\":[\"create\",\"read\",\"update\",\"pause\","
                    + "\"delete\"],\"inference\":[\"create\",\"read\",\"update\",\"wake\",\"release\","
                    + "\"delete\"],\"gpu\":[\"read\",\"release\"],\"quota\":[\"read\",\"update\"],"
                    + "\"dataset\":[\"upload\",\"read\",\"delete\"],\"assistant\":[\"call\","
                    + "\"read_history\",\"delete_history\"]}",
            "TRAINER", "{\"training\":[\"create\",\"read\",\"update\",\"pause\",\"delete\"],"
                    + "\"dataset\":[\"upload\",\"read\",\"delete\"],\"inference\":[\"read\"],"
                    + "\"gpu\":[\"read\"],\"quota\":[\"read\"],\"assistant\":[\"call\",\"read_history\"]}",
            "OBSERVER", "{\"training\":[\"read\"],\"inference\":[\"read\"],\"gpu\":[\"read\"],"
                    + "\"quota\":[\"read\"],\"assistant\":[\"call\",\"read_history\"]}");

    private PermissionPresets() {
    }

    /**
     * 取角色默认权限。
     *
     * @param code 角色码
     * @return 权限 JSON（未知返回空对象）
     */
    public static String get(String code) {
        return PRESETS.getOrDefault(code, "{}");
    }
}
