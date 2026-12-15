/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.scheduler.app.service;

import com.maas.scheduler.adapter.web.dto.GpuResponses;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 构建 GPU 告警邮件上下文：把规则、事件、现场证据和处置入口整理成人话。
 *
 * <p>只读聚合；现场数据获取失败时降级为事件本身，不阻断告警发送。</p>
 */
@Component
public class GpuAlertContextBuilder {

    private static final long MIB = 1024L * 1024L;
    private static final long GIB = MIB * 1024L;

    private final GpuUsageService usageService;
    private final String webBaseUrl;
    private final String runbookUrl;
    private final String environment;

    public GpuAlertContextBuilder(
            GpuUsageService usageService,
            @Value("${maas.gpu.alert.web-base-url:}") String webBaseUrl,
            @Value("${maas.gpu.alert.runbook-url:}") String runbookUrl,
            @Value("${maas.gpu.alert.environment:}") String environment) {
        this.usageService = usageService;
        this.webBaseUrl = trimSlash(webBaseUrl);
        this.runbookUrl = trimSlash(runbookUrl);
        this.environment = environment == null ? "" : environment;
    }

    /**
     * 构建触发上下文。
     *
     * @param rule       规则
     * @param incidentId 事件 ID
     * @param nodeId     节点
     * @param deviceIndex 卡序号，可空
     * @param value      当前值
     * @param firedAt    触发时间
     * @return 邮件上下文
     */
    public GpuAlertContext build(GpuAlertService.Rule rule, long incidentId, String nodeId,
                                 Integer deviceIndex, double value, OffsetDateTime firedAt) {
        GpuResponses.UsageView usage = safeUsage();
        GpuResponses.UnmanagedView resident = findResident(usage, nodeId, deviceIndex);
        Integer effectiveDevice = deviceIndex != null ? deviceIndex
                : resident == null ? null : resident.deviceIndex();
        GpuResponses.DeviceUsageView device = findDevice(usage, nodeId, effectiveDevice);
        String hostname = resident != null ? resident.hostname() : device == null ? null : device.hostname();
        String current = formatMetric(rule.metric(), value);
        String threshold = formatThreshold(rule);
        return new GpuAlertContext(incidentId, "firing", rule.severity(), rule.id(), rule.name(),
                rule.metric(), current, threshold, rule.durationSeconds(), firedAt, null, nodeId,
                hostname, effectiveDevice, summary(rule, nodeId, effectiveDevice, current, threshold, resident),
                impact(rule, resident), evidence(resident, device), links(), environment);
    }

    /**
     * 上下文缺失时的降级构建。
     *
     * @param rule  规则
     * @param event 事件
     * @return 最小上下文
     */
    public GpuAlertContext fallback(GpuAlertService.Rule rule, GpuAlertService.Event event) {
        double value = event.value() == null ? 0 : event.value();
        String current = formatMetric(rule.metric(), value);
        List<GpuAlertContext.Evidence> evidence = new ArrayList<>();
        evidence.add(new GpuAlertContext.Evidence("节点", safe(event.nodeId())));
        if (event.deviceIndex() != null) {
            evidence.add(new GpuAlertContext.Evidence("GPU", deviceLabel(event.deviceIndex())));
        }
        return new GpuAlertContext(event.id(), event.status(), rule.severity(), rule.id(), rule.name(),
                rule.metric(), current, formatThreshold(rule), rule.durationSeconds(), event.firedAt(),
                event.resolvedAt(), event.nodeId(), null, event.deviceIndex(),
                event.message() == null ? rule.name() : event.message(), impact(rule, null),
                evidence, links(), environment);
    }

    /** 安全获取用量快照。 */
    private GpuResponses.UsageView safeUsage() {
        try {
            return usageService.usage();
        } catch (RuntimeException ex) {
            return null;
        }
    }

    /** 找到已知驻留明细。 */
    private static GpuResponses.UnmanagedView findResident(GpuResponses.UsageView usage,
                                                           String nodeId, Integer deviceIndex) {
        if (usage == null) {
            return null;
        }
        return usage.unmanaged().stream()
                .filter(item -> "RESIDENT_UNLEASED".equals(item.managedStatus()))
                .filter(item -> Objects.equals(item.nodeId(), nodeId))
                .filter(item -> deviceIndex == null || Objects.equals(item.deviceIndex(), deviceIndex))
                .findFirst().orElse(null);
    }

    /** 找到设备用量明细。 */
    private static GpuResponses.DeviceUsageView findDevice(GpuResponses.UsageView usage,
                                                           String nodeId, Integer deviceIndex) {
        if (usage == null) {
            return null;
        }
        return usage.devices().stream()
                .filter(item -> Objects.equals(item.nodeId(), nodeId))
                .filter(item -> deviceIndex == null || Objects.equals(item.deviceIndex(), deviceIndex))
                .findFirst().orElse(null);
    }

    /** 生成证据行。 */
    private static List<GpuAlertContext.Evidence> evidence(GpuResponses.UnmanagedView resident,
                                                           GpuResponses.DeviceUsageView device) {
        List<GpuAlertContext.Evidence> rows = new ArrayList<>();
        if (resident != null) {
            add(rows, "worker", resident.knownWorker());
            add(rows, "container", resident.containerName());
            add(rows, "常驻显存", formatBytes(resident.vramUsedBytes()));
            add(rows, "PID", pids(resident.pids()));
            rows.add(new GpuAlertContext.Evidence("租约状态", "未绑定 GPU 租约"));
        } else if (device != null) {
            add(rows, "实际占用", formatBytes(device.actualUsedBytes()));
            add(rows, "显存总量", formatBytes(device.totalBytes()));
            add(rows, "活跃租约", device.activeLeaseCount() + " 个");
        }
        return rows;
    }

    /** 生成摘要。 */
    private String summary(GpuAlertService.Rule rule, String nodeId, Integer deviceIndex,
                           String current, String threshold, GpuResponses.UnmanagedView resident) {
        String target = nodeId + " / " + deviceLabel(deviceIndex);
        if ("known_resident_count".equals(rule.metric()) && resident != null) {
            String worker = blank(resident.knownWorker()) ? "已知 worker" : resident.knownWorker();
            return "节点 " + target + " 检测到 " + worker + " 常驻占用 "
                    + formatBytes(resident.vramUsedBytes()) + "，但没有对应的 GPU 租约。";
        }
        if ("known_resident_count".equals(rule.metric())) {
            return "节点 " + target + " 检测到已知驻留事件，但没有找到具体驻留明细。";
        }
        if (rule.metric().endsWith("_count")) {
            return "节点 " + target + " 在近 " + rule.durationSeconds() + " 秒内检测到 "
                    + metricLabel(rule.metric()) + " " + current + "，超过阈值 " + threshold + "。";
        }
        return "节点 " + target + " 当前 " + metricLabel(rule.metric()) + " 为 "
                + current + "，超过规则阈值 " + threshold + "。";
    }

    /** 生成影响说明。 */
    private static String impact(GpuAlertService.Rule rule, GpuResponses.UnmanagedView resident) {
        if ("known_resident_count".equals(rule.metric())) {
            return resident != null
                    ? "GPU Governor 依赖租约计算可分配显存。缺少租约可能导致准入判断与实际占用不一致，新任务可能排队或启动失败。"
                    : "已知驻留事件缺少现场明细，可能导致显存核算与实际占用不一致。";
        }
        return switch (rule.metric()) {
            case "vram_used_bytes" -> "显存占用接近或超过阈值，可能影响新任务准入或导致 OOM。";
            case "temp_c" -> "GPU 温度持续超过阈值可能触发降频，影响任务稳定性。";
            case "power_w" -> "GPU 功率持续超过阈值，请关注散热和电源余量。";
            case "util_percent", "memory_utilization" -> "GPU 资源持续高负载，可能拉长任务等待时间。";
            case "idle_unload_count", "guard_unload_count", "cache_eviction_count" ->
                    "运行时发生了卸载/淘汰事件，请确认是否影响正在运行的任务。";
            case "observed_mismatch_count" -> "实际显存下降与运行时上报不一致，可能影响租约释放判断。";
            default -> "指标超过规则阈值，请结合节点现场情况判断影响。";
        };
    }

    /** 生成处置链接。 */
    private List<GpuAlertContext.Link> links() {
        List<GpuAlertContext.Link> rows = new ArrayList<>();
        if (httpUrl(webBaseUrl)) {
            rows.add(new GpuAlertContext.Link("打开 GPU 资源页", webBaseUrl + "/gpu"));
            rows.add(new GpuAlertContext.Link("打开 GPU 租约页", webBaseUrl + "/gpu/allocations"));
            rows.add(new GpuAlertContext.Link("查看 GPU 事件", webBaseUrl + "/gpu/events"));
        }
        if (httpUrl(runbookUrl)) {
            rows.add(new GpuAlertContext.Link("查看 Runbook", runbookUrl));
        }
        return rows;
    }

    /** 格式化指标值。 */
    static String formatMetric(String metric, double value) {
        return switch (metric) {
            case "vram_used_bytes" -> formatBytes((long) value);
            case "util_percent", "memory_utilization" -> String.format(Locale.ROOT, "%.1f%%", value);
            case "temp_c" -> String.format(Locale.ROOT, "%.1f℃", value);
            case "power_w" -> String.format(Locale.ROOT, "%.0fW", value);
            case "known_resident_count", "idle_unload_count", "guard_unload_count",
                    "cache_eviction_count", "observed_mismatch_count",
                    "lease_timeout_count", "orphaned_count" ->
                    String.format(Locale.ROOT, "%.0f 次", value);
            default -> String.format(Locale.ROOT, "%.2f", value);
        };
    }

    /** 格式化阈值表达式。 */
    static String formatThreshold(GpuAlertService.Rule rule) {
        return rule.operator() + " " + formatMetric(rule.metric(), rule.threshold());
    }

    /** 字节转可读容量。 */
    static String formatBytes(Long bytes) {
        if (bytes == null) {
            return "未知";
        }
        if (bytes >= GIB) {
            return String.format(Locale.ROOT, "%.1f GiB", bytes / (double) GIB);
        }
        return String.format(Locale.ROOT, "%.0f MiB", bytes / (double) MIB);
    }

    /** 指标中文名。 */
    private static String metricLabel(String metric) {
        return switch (metric) {
            case "util_percent" -> "GPU 利用率";
            case "memory_utilization" -> "显存利用率";
            case "temp_c" -> "GPU 温度";
            case "power_w" -> "GPU 功率";
            case "vram_used_bytes" -> "已用显存";
            case "known_resident_count" -> "已知驻留事件";
            case "idle_unload_count" -> "空闲卸载事件";
            case "guard_unload_count" -> "Guard 卸载事件";
            case "cache_eviction_count" -> "缓存淘汰事件";
            case "observed_mismatch_count" -> "释放偏差事件";
            case "lease_timeout_count" -> "GPU 排队超时事件";
            case "orphaned_count" -> "GPU 孤儿租约事件";
            default -> metric;
        };
    }

    /** 卡标签。 */
    private static String deviceLabel(Integer deviceIndex) {
        return deviceIndex == null ? "GPU all" : "GPU" + deviceIndex;
    }

    /** PID 列表。 */
    private static String pids(List<Long> pids) {
        return pids == null || pids.isEmpty() ? "未上报" : pids.toString();
    }

    /** 追加非空证据。 */
    private static void add(List<GpuAlertContext.Evidence> rows, String label, String value) {
        if (!blank(value)) {
            rows.add(new GpuAlertContext.Evidence(label, value));
        }
    }

    /** 空值判断。 */
    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    /** 空值安全。 */
    private static String safe(String value) {
        return value == null ? "" : value;
    }

    /** 仅允许 http(s) 链接。 */
    private static boolean httpUrl(String value) {
        return value != null && (value.startsWith("http://") || value.startsWith("https://"));
    }

    /** 去除 URL 末尾斜杠。 */
    private static String trimSlash(String value) {
        return value == null ? "" : value.trim().replaceAll("/+$", "");
    }
}
