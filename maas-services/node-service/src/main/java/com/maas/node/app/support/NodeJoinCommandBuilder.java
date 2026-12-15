/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.app.support;

import java.time.ZoneId;
import java.util.regex.Pattern;

/**
 * 节点一键接入命令构造：把管理面时区注入节点安装脚本，
 * 避免海外部署时算力节点/组件回落到默认 Asia/Shanghai。
 */
public final class NodeJoinCommandBuilder {

    private static final Pattern VALID_ZONE = Pattern.compile("[A-Za-z0-9_+./-]+");
    private static final String DEFAULT_ZONE = "Asia/Shanghai";

    private NodeJoinCommandBuilder() {
    }

    /** 解析管理面时区：MAAS_TZ → TZ → JVM 默认。 */
    public static String resolveZone() {
        String tz = firstNonBlank(System.getenv("MAAS_TZ"), System.getenv("TZ"));
        if (tz != null && VALID_ZONE.matcher(tz).matches()) {
            return tz;
        }
        String id = ZoneId.systemDefault().getId();
        return VALID_ZONE.matcher(id).matches() ? id : DEFAULT_ZONE;
    }

    /** Linux/macOS 一键接入命令（带 TZ/MAAS_TZ）。 */
    public static String linux(String base, String code) {
        return linux(base, code, resolveZone());
    }

    /** Linux/macOS 一键接入命令（显式时区）。 */
    public static String linux(String base, String code, String zone) {
        String tz = sanitize(zone);
        return "curl -fsSL \"" + base + "/install-node-agent.sh?join=" + code
                + "\" | TZ=" + tz + " MAAS_TZ=" + tz + " bash";
    }

    /** Windows 一键接入命令（带 TZ/MAAS_TZ）。 */
    public static String windows(String base, String code) {
        return windows(base, code, resolveZone());
    }

    /** Windows 一键接入命令（显式时区）。 */
    public static String windows(String base, String code, String zone) {
        String tz = sanitize(zone);
        return "powershell -ExecutionPolicy Bypass -Command \"$env:TZ='" + tz
                + "';$env:MAAS_TZ='" + tz + "'; irm '"
                + base + "/bootstrap-windows.ps1?join=" + code + "' | iex\"";
    }

    /** 仅允许合法 IANA 时区字符，非法时回退默认值。 */
    private static String sanitize(String zone) {
        return zone != null && VALID_ZONE.matcher(zone).matches() ? zone : DEFAULT_ZONE;
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return null;
    }
}
