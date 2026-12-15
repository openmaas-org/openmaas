/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.app.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.maas.node.app.port.EngineCatalog;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * 引擎解析器（P1：仅按硬件能力判定，不含模型/显存）。
 *
 * <p>输入节点硬件能力（hardware-capability）与引擎清单，输出“推荐 / 可用 / 实验”三态及原因。
 * 单一事实源在管理面（ADR-0006）。</p>
 *
 * <p>分层：app/service。</p>
 */
@Service
public class EngineResolver {

    private final EngineCatalog catalog;

    public EngineResolver(EngineCatalog catalog) {
        this.catalog = catalog;
    }

    /** 单引擎兼容结论。 */
    public record EngineCompatibility(String engine, String displayName, String status,
                                      String supportLevel, List<String> modelFormats,
                                      String backend, String image,
                                      List<String> reasons, String notes) {
    }

    /** 节点引擎兼容响应。 */
    public record EngineCompatibilityResponse(String vendor, String arch, String runtime,
                                              String recommendedEngine,
                                              List<EngineCompatibility> engines) {
    }

    /**
     * 解析节点可用引擎。
     *
     * @param capability 节点硬件能力（hardware-capability JSON）
     * @return 兼容结论（三态 + 原因）
     */
    public EngineCompatibilityResponse resolve(JsonNode capability) {
        String vendor = "cpu";
        String arch = "";
        String driver = null;
        boolean toolReady = true;
        String platform = "";
        JsonNode accs = capability == null ? null : capability.path("accelerators");
        if (accs != null && accs.isArray() && !accs.isEmpty()) {
            JsonNode a = accs.get(0);
            vendor = a.path("vendor").asText("cpu");
            arch = a.path("arch").asText("");
            driver = a.path("driver_version").asText(null);
            toolReady = a.path("container_tool_ready").asBoolean(true);
            platform = a.path("platform").asText("");
        }
        String hostArch = capability == null ? "" : capability.path("host").path("arch").asText("");
        // Jetson：vendor=nvidia 且平台为 l4t（或宿主为 arm64/aarch64）→ 走独立 cuda-jetson 后端，避免误用通用 cuda-amd64
        boolean jetson = "nvidia".equals(vendor)
                && ("l4t".equalsIgnoreCase(platform) || isArm(hostArch));
        String runtime = capability == null ? "docker"
                : capability.path("host").path("container_runtime").asText("docker");

        List<EngineCompatibility> result = new ArrayList<>();
        String recommended = null;
        for (JsonNode e : catalog.engines()) {
            EngineCompatibility c = evaluate(e, vendor, arch, driver, runtime, toolReady, jetson);
            if (c == null) {
                continue;
            }
            result.add(c);
            if (recommended == null && "recommended".equals(c.status())) {
                recommended = c.engine();
            }
        }
        return new EngineCompatibilityResponse(vendor, arch, runtime, recommended, result);
    }

    private static boolean isArm(String arch) {
        if (arch == null) {
            return false;
        }
        String a = arch.toLowerCase();
        return a.contains("arm64") || a.contains("aarch64");
    }

    /** 单引擎判定；不兼容（厂商/运行时）时返回 null（不展示）。 */
    private EngineCompatibility evaluate(JsonNode e, String vendor, String arch, String driver,
                                         String runtime, boolean toolReady, boolean jetson) {
        String id = e.path("id").asText();
        String display = e.path("display_name").asText();
        JsonNode req = e.path("requirements");
        if (!supportsVendor(req, vendor)) {
            return null;
        }
        if (!supportsRuntime(req, runtime)) {
            return null;
        }
        String baseLevel = e.path("support_level").path(vendor).asText("experimental");
        String status = switch (baseLevel) {
            case "official" -> "recommended";
            case "community" -> "compatible";
            default -> "experimental";
        };
        List<String> reasons = new ArrayList<>();
        if (!archSupported(req, vendor, arch)) {
            status = "experimental";
            reasons.add("架构未在支持列表: " + arch);
        }
        if (!driverOk(req, vendor, driver)) {
            status = "experimental";
            reasons.add("驱动低于最低要求 " + req.path("min_driver").path(vendor).asText());
        }
        if (!toolReady && ("nvidia".equals(vendor) || "amd".equals(vendor))) {
            status = "experimental";
            reasons.add("容器工具链未就绪");
        }
        List<String> formats = new ArrayList<>();
        e.path("model_formats").forEach(f -> formats.add(f.asText()));
        String[] backendImage = pickBackendImage(e.path("images"), vendor, jetson);
        String notes = e.path("notes").asText("");
        return new EngineCompatibility(id, display, status, baseLevel, formats,
                backendImage[0], backendImage[1], reasons, notes);
    }

    /** 按节点厂商（含 Jetson 平台）选择后端镜像：cuda-jetson/cuda/rocm/xpu/cpu/default…，取不到则取清单首个。 */
    private static String[] pickBackendImage(JsonNode images, String vendor, boolean jetson) {
        String[] candidates = switch (vendor == null ? "" : vendor) {
            case "nvidia" -> jetson
                    ? new String[]{"cuda-jetson", "cuda", "gpu", "default"}
                    : new String[]{"cuda", "gpu", "default"};
            case "amd" -> new String[]{"rocm", "gpu", "default"};
            case "intel" -> new String[]{"xpu", "intel", "cpu", "default"};
            case "apple" -> new String[]{"metal", "cpu", "default"};
            case "ascend" -> new String[]{"ascend", "npu", "default"};
            case "cpu" -> new String[]{"cpu", "default"};
            default -> new String[]{"default", "cpu"};
        };
        for (String c : candidates) {
            JsonNode img = images.path(c);
            if (!img.isMissingNode() && img.hasNonNull("image")) {
                return new String[]{c, img.path("image").asText()};
            }
        }
        var it = images.fields();
        if (it.hasNext()) {
            var e = it.next();
            return new String[]{e.getKey(), e.getValue().path("image").asText(null)};
        }
        return new String[]{null, null};
    }

    private boolean supportsVendor(JsonNode req, String vendor) {
        JsonNode vendors = req.path("vendor");
        if (!vendors.isArray() || vendors.isEmpty()) {
            return true;
        }
        for (JsonNode v : vendors) {
            if (vendor.equals(v.asText())) {
                return true;
            }
        }
        return false;
    }

    private boolean supportsRuntime(JsonNode req, String runtime) {
        JsonNode runtimes = req.path("runtime");
        if (!runtimes.isArray() || runtimes.isEmpty() || runtime == null || runtime.isBlank()
                || "unknown".equals(runtime)) {
            return true;
        }
        for (JsonNode r : runtimes) {
            if (runtime.equals(r.asText())) {
                return true;
            }
        }
        return false;
    }

    private boolean archSupported(JsonNode req, String vendor, String arch) {
        JsonNode archs = req.path("arch").path(vendor);
        if (!archs.isArray() || archs.isEmpty() || arch == null || arch.isBlank()) {
            return true;
        }
        for (JsonNode a : archs) {
            if (arch.equals(a.asText())) {
                return true;
            }
        }
        return false;
    }

    private boolean driverOk(JsonNode req, String vendor, String driver) {
        String min = req.path("min_driver").path(vendor).asText(null);
        if (min == null || min.isBlank() || driver == null || driver.isBlank()) {
            return true;
        }
        return compareVersion(driver, min) >= 0;
    }

    /** 版本比较：按段解析数字，非数字段视为 0。 */
    private static int compareVersion(String a, String b) {
        String[] pa = a.split("[.\\-+]");
        String[] pb = b.split("[.\\-+]");
        int n = Math.max(pa.length, pb.length);
        for (int i = 0; i < n; i++) {
            int va = i < pa.length ? leadingInt(pa[i]) : 0;
            int vb = i < pb.length ? leadingInt(pb[i]) : 0;
            if (va != vb) {
                return Integer.compare(va, vb);
            }
        }
        return 0;
    }

    private static int leadingInt(String s) {
        int i = 0;
        while (i < s.length() && Character.isDigit(s.charAt(i))) {
            i++;
        }
        return i == 0 ? 0 : Integer.parseInt(s.substring(0, i));
    }
}
