/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.scheduler.app.service;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import org.springframework.web.util.HtmlUtils;

/**
 * GPU 告警邮件渲染：主题、纯文本、HTML 和 IM 短消息。
 *
 * <p>内容顺序固定为：发生了什么 → 影响 → 关键事实 → 证据 → 建议处理 → 页脚。</p>
 */
public final class GpuAlertEmailRenderer {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    /** 邮件展示时区：跟随部署配置的 MAAS_TZ/TZ，未配置时用 JVM 默认。 */
    private static final ZoneId DISPLAY_ZONE = resolveDisplayZone();
    private static final String FONT = "-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,'Helvetica Neue',Arial,sans-serif";

    private GpuAlertEmailRenderer() {
    }

    /** 邮件主题。 */
    public static String subject(GpuAlertContext ctx) {
        String prefix = resolved(ctx) ? "🟢 [已恢复][GPU告警]"
                : severityEmoji(ctx.severity()) + " [GPU告警][" + severityLabel(ctx.severity()) + "]";
        String env = blank(ctx.environment()) ? "" : "[" + ctx.environment() + "]";
        String target = blank(ctx.nodeId()) ? "GPU 节点" : ctx.nodeId();
        if (ctx.deviceIndex() != null) {
            target += " / GPU" + ctx.deviceIndex();
        }
        return truncate((prefix + env + " " + target + "：" + ctx.ruleName()).replaceAll("[\\r\\n]+", " "), 120);
    }

    /** IM/Webhook 短消息。 */
    public static String shortMessage(GpuAlertContext ctx) {
        String action = ctx.links() == null || ctx.links().isEmpty() ? ""
                : " 处置：" + ctx.links().get(0).label() + " " + ctx.links().get(0).url();
        return statusEmoji(ctx) + " [" + statusLabel(ctx) + "] " + ctx.summary()
                + " 影响：" + ctx.impact() + action;
    }

    /** 纯文本邮件。 */
    public static String text(GpuAlertContext ctx) {
        StringBuilder sb = new StringBuilder();
        sb.append(statusEmoji(ctx)).append(" [").append(severityLabel(ctx.severity())).append("] ")
                .append(statusLabel(ctx)).append("\n\n");
        sb.append("发生了什么\n").append(ctx.summary()).append("\n\n");
        sb.append("为什么需要关注\n").append(ctx.impact()).append("\n\n");
        sb.append("关键事实\n");
        for (String[] row : facts(ctx)) {
            sb.append(row[0]).append(": ").append(row[1]).append('\n');
        }
        appendEvidenceText(sb, ctx.evidence());
        appendActionsText(sb, ctx);
        sb.append("\n此邮件由 MaaS 自动发送。链接需要登录；未登录会自动跳转登录并返回原页面。\n");
        if (!blank(ctx.environment())) {
            sb.append("环境: ").append(ctx.environment()).append(" | ");
        }
        sb.append("事件 ID: ").append(ctx.incidentId())
                .append(" | 状态: ").append(ctx.status()).append('\n');
        return sb.toString();
    }

    /** HTML 邮件。 */
    public static String html(GpuAlertContext ctx) {
        String color = statusColor(ctx);
        StringBuilder sb = new StringBuilder(4096);
        sb.append("<!doctype html><html><head><meta charset=\"UTF-8\">")
                .append("<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">")
                .append("<meta name=\"color-scheme\" content=\"light dark\">")
                .append("</head><body style=\"margin:0;padding:0;background:#f3f4f6;\">")
                .append("<div style=\"display:none;max-height:0;overflow:hidden;opacity:0;\">")
                .append(esc(ctx.summary())).append("</div>")
                .append("<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" ")
                .append("style=\"background:#f3f4f6;padding:24px 12px;\"><tr><td align=\"center\">")
                .append("<table role=\"presentation\" width=\"600\" cellpadding=\"0\" cellspacing=\"0\" ")
                .append("style=\"max-width:600px;width:100%;background:#ffffff;border:1px solid #e5e7eb;")
                .append("border-top:4px solid ").append(color).append(";border-radius:8px;font-family:")
                .append(FONT).append(";color:#111827;\">");
        appendHeader(sb, ctx, color);
        appendSection(sb, "发生了什么", esc(ctx.summary()));
        appendSection(sb, "为什么需要关注", esc(ctx.impact()));
        appendFacts(sb, ctx);
        appendEvidence(sb, ctx.evidence());
        appendActions(sb, ctx);
        appendFooter(sb, ctx);
        sb.append("</table></td></tr></table></body></html>");
        return sb.toString();
    }


    /** 审计摘要邮件主题。 */
    public static String auditSubject(OffsetDateTime at) {
        return "[GPU AUDIT] GPU 运行摘要 · " + time(at);
    }

    /** 审计摘要纯文本。 */
    public static String auditText(OffsetDateTime at, List<String[]> facts) {
        StringBuilder sb = new StringBuilder();
        sb.append("GPU 运行审计摘要\n");
        sb.append("时间: ").append(time(at)).append("\n\n");
        sb.append("关键数据\n");
        for (String[] row : facts) {
            sb.append(row[0]).append(": ").append(row[1]).append('\n');
        }
        sb.append("\n此邮件由 MaaS 自动发送。\n");
        return sb.toString();
    }

    /** 审计摘要 HTML，复用告警邮件的版式与安全转义。 */
    public static String auditHtml(OffsetDateTime at, List<String[]> facts) {
        String color = "#2563eb";
        StringBuilder sb = new StringBuilder(4096);
        sb.append("<!doctype html><html><head><meta charset=\"UTF-8\">")
                .append("<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">")
                .append("<meta name=\"color-scheme\" content=\"light dark\">")
                .append("</head><body style=\"margin:0;padding:0;background:#f3f4f6;\">")
                .append("<div style=\"display:none;max-height:0;overflow:hidden;opacity:0;\">")
                .append("GPU 运行审计摘要</div>")
                .append("<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" ")
                .append("style=\"background:#f3f4f6;padding:24px 12px;\"><tr><td align=\"center\">")
                .append("<table role=\"presentation\" width=\"600\" cellpadding=\"0\" cellspacing=\"0\" ")
                .append("style=\"max-width:600px;width:100%;background:#ffffff;border:1px solid #e5e7eb;")
                .append("border-top:4px solid ").append(color).append(";border-radius:8px;font-family:")
                .append(FONT).append(";color:#111827;\">")
                .append("<tr><td style=\"padding:24px 28px 8px;\">")
                .append("<span style=\"display:inline-block;padding:4px 10px;border-radius:999px;")
                .append("background:#eff6ff;color:#1d4ed8;font-size:12px;font-weight:700;\">GPU AUDIT</span>")
                .append("<h1 style=\"margin:14px 0 6px;font-size:22px;line-height:1.35;color:")
                .append(color).append(";\">GPU 运行审计摘要</h1>")
                .append("<div style=\"font-size:13px;color:#6b7280;\">")
                .append(esc(time(at))).append(" · 最近 24 小时</div></td></tr>");
        appendAuditFacts(sb, facts);
        appendSection(sb, "说明", "本邮件为定时审计摘要，不代表故障告警；如需处理请查看 GPU 资源页。");
        sb.append("<tr><td style=\"padding:18px 28px 24px;border-top:1px solid #e5e7eb;")
                .append("font-size:12px;line-height:1.7;color:#6b7280;\">")
                .append("此邮件由 MaaS 自动发送。</td></tr>")
                .append("</table></td></tr></table></body></html>");
        return sb.toString();
    }

    /** 审计事实表。 */
    private static void appendAuditFacts(StringBuilder sb, List<String[]> facts) {
        sb.append("<tr><td style=\"padding:12px 28px;\">")
                .append("<h2 style=\"margin:0 0 10px;font-size:15px;color:#111827;\">关键数据</h2>")
                .append("<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" ")
                .append("style=\"border-collapse:collapse;font-size:13px;\">");
        for (String[] row : facts) {
            sb.append("<tr><td style=\"padding:7px 0;color:#6b7280;width:150px;vertical-align:top;\">")
                    .append(esc(row[0])).append("</td><td style=\"padding:7px 0;color:#111827;\">")
                    .append(esc(row[1])).append("</td></tr>");
        }
        sb.append("</table></td></tr>");
    }

    /** 标题区。 */
    private static void appendHeader(StringBuilder sb, GpuAlertContext ctx, String color) {
        sb.append("<tr><td style=\"padding:24px 28px 8px;\">")
                .append("<span style=\"display:inline-block;padding:4px 10px;border-radius:999px;")
                .append("background:").append(color).append(";color:#ffffff;font-size:12px;font-weight:700;\">")
                .append(esc(severityLabel(ctx.severity()))).append("</span> ")
                .append("<span style=\"display:inline-block;padding:4px 10px;border-radius:999px;")
                .append("background:#f3f4f6;color:#374151;font-size:12px;font-weight:600;\">")
                .append(esc(statusLabel(ctx))).append("</span>")
                .append("<h1 style=\"margin:14px 0 6px;font-size:22px;line-height:1.35;color:")
                .append(color).append(";\">")
                .append(esc(ctx.ruleName())).append("</h1>")
                .append("<div style=\"font-size:13px;color:#6b7280;\">")
                .append(esc(targetLabel(ctx))).append(" · ").append(esc(time(ctx.firedAt())))
                .append("</div></td></tr>");
    }

    /** 通用段落。 */
    private static void appendSection(StringBuilder sb, String title, String body) {
        sb.append("<tr><td style=\"padding:12px 28px;\">")
                .append("<h2 style=\"margin:0 0 6px;font-size:15px;color:#111827;\">")
                .append(esc(title)).append("</h2>")
                .append("<div style=\"font-size:14px;line-height:1.7;color:#374151;\">")
                .append(body).append("</div></td></tr>");
    }

    /** 关键事实表。 */
    private static void appendFacts(StringBuilder sb, GpuAlertContext ctx) {
        sb.append("<tr><td style=\"padding:12px 28px;\">")
                .append("<h2 style=\"margin:0 0 10px;font-size:15px;color:#111827;\">关键事实</h2>")
                .append("<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" ")
                .append("style=\"border-collapse:collapse;font-size:13px;\">");
        for (String[] row : facts(ctx)) {
            sb.append("<tr><td style=\"padding:7px 0;color:#6b7280;width:120px;vertical-align:top;\">")
                    .append(esc(row[0])).append("</td><td style=\"padding:7px 0;color:#111827;\">")
                    .append(esc(row[1])).append("</td></tr>");
        }
        sb.append("</table></td></tr>");
    }

    /** 证据区。 */
    private static void appendEvidence(StringBuilder sb, List<GpuAlertContext.Evidence> rows) {
        if (rows == null || rows.isEmpty()) {
            return;
        }
        sb.append("<tr><td style=\"padding:12px 28px;\">")
                .append("<h2 style=\"margin:0 0 10px;font-size:15px;color:#111827;\">证据</h2>")
                .append("<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" ")
                .append("style=\"background:#f9fafb;border:1px solid #e5e7eb;border-radius:6px;")
                .append("font-size:13px;\">");
        for (GpuAlertContext.Evidence row : rows) {
            sb.append("<tr><td style=\"padding:7px 12px;color:#6b7280;width:120px;\">")
                    .append(esc(row.label())).append("</td><td style=\"padding:7px 12px;color:#111827;\">")
                    .append(esc(row.value())).append("</td></tr>");
        }
        sb.append("</table></td></tr>");
    }

    /** 处置按钮。 */
    private static void appendActions(StringBuilder sb, GpuAlertContext ctx) {
        List<GpuAlertContext.Link> links = ctx.links();
        sb.append("<tr><td style=\"padding:16px 28px 8px;\">")
                .append("<h2 style=\"margin:0 0 10px;font-size:15px;color:#111827;\">建议处理</h2>");
        if (resolved(ctx)) {
            sb.append("<div style=\"font-size:14px;line-height:1.7;color:#374151;\">")
                    .append("无需操作。如需复盘，请查看事件时间线。</div>");
        } else {
            sb.append("<ol style=\"margin:0;padding-left:20px;font-size:14px;line-height:1.8;color:#374151;\">");
            for (String action : actions(ctx)) {
                sb.append("<li>").append(esc(action)).append("</li>");
            }
            sb.append("</ol>");
        }
        if (links != null && !links.isEmpty()) {
            sb.append("<div style=\"margin-top:16px;\">");
            for (GpuAlertContext.Link link : links) {
                sb.append("<a href=\"").append(esc(link.url())).append("\" style=\"display:inline-block;")
                        .append("margin:0 8px 8px 0;padding:9px 14px;background:#111827;color:#ffffff;")
                        .append("text-decoration:none;border-radius:6px;font-size:13px;font-weight:600;\">")
                        .append(esc(link.label())).append("</a>");
            }
            sb.append("</div>");
        }
        sb.append("</td></tr>");
    }

    /** 页脚。 */
    private static void appendFooter(StringBuilder sb, GpuAlertContext ctx) {
        sb.append("<tr><td style=\"padding:18px 28px 24px;border-top:1px solid #e5e7eb;")
                .append("font-size:12px;line-height:1.7;color:#6b7280;\">")
                .append("此邮件由 MaaS 自动发送。链接需要登录；未登录会自动跳转登录并返回原页面。");
        if (!blank(ctx.environment())) {
            sb.append(" 环境：").append(esc(ctx.environment())).append("。");
        }
        sb.append("<br>事件 ID：").append(ctx.incidentId()).append(" · 状态：")
                .append(esc(ctx.status())).append(" · 规则：").append(esc(ctx.ruleName()))
                .append("</td></tr>");
    }

    /** 关键事实。 */
    private static List<String[]> facts(GpuAlertContext ctx) {
        List<String[]> rows = new java.util.ArrayList<>();
        rows.add(new String[]{"状态", statusLabel(ctx)});
        rows.add(new String[]{"节点", targetLabel(ctx)});
        if (!blank(ctx.hostname())) {
            rows.add(new String[]{"主机名", ctx.hostname()});
        }
        rows.add(new String[]{"当前值", ctx.currentValue()});
        rows.add(new String[]{"阈值", ctx.threshold()});
        rows.add(new String[]{"持续", durationText(ctx)});
        rows.add(new String[]{"首次触发", time(ctx.firedAt())});
        if (ctx.resolvedAt() != null) {
            rows.add(new String[]{"恢复时间", time(ctx.resolvedAt())});
        }
        rows.add(new String[]{"事件 ID", String.valueOf(ctx.incidentId())});
        if (!blank(ctx.environment())) {
            rows.add(new String[]{"环境", ctx.environment()});
        }
        return rows;
    }

    /** 文本证据。 */
    private static void appendEvidenceText(StringBuilder sb, List<GpuAlertContext.Evidence> rows) {
        if (rows == null || rows.isEmpty()) {
            return;
        }
        sb.append("\n证据\n");
        for (GpuAlertContext.Evidence row : rows) {
            sb.append("- ").append(row.label()).append(": ").append(row.value()).append('\n');
        }
    }

    /** 文本处置。 */
    private static void appendActionsText(StringBuilder sb, GpuAlertContext ctx) {
        sb.append("\n建议处理\n");
        if (resolved(ctx)) {
            sb.append("无需操作。如需复盘，请查看事件时间线。\n");
        } else {
            List<String> actions = actions(ctx);
            for (int i = 0; i < actions.size(); i++) {
                sb.append(i + 1).append(". ").append(actions.get(i)).append('\n');
            }
        }
        if (ctx.links() != null && !ctx.links().isEmpty()) {
            sb.append('\n');
            for (GpuAlertContext.Link link : ctx.links()) {
                sb.append("- ").append(link.label()).append(": ").append(link.url()).append('\n');
            }
        }
    }

    /** 按指标生成处置建议。 */
    private static List<String> actions(GpuAlertContext ctx) {
        if ("known_resident_count".equals(ctx.metric())) {
            return List.of("打开 GPU 租约页，确认该节点/GPU 的租约状态。",
                    "检查对应 worker/container 日志；如为已知驻留，修复租约上报。",
                    "确认是孤儿占用后，再走确认流程；不要直接 kill 进程。");
        }
        return switch (ctx.metric()) {
            case "temp_c" -> List.of("打开 GPU 资源页，确认温度、风扇和当前负载。",
                    "检查机箱散热和环境温度；必要时降低任务负载。",
                    "如持续高温，联系值班处理，避免触发降频。");
            case "power_w" -> List.of("打开 GPU 资源页，确认功率曲线和负载。",
                    "检查电源余量与散热条件。",
                    "如持续超阈值，联系值班评估扩容或限流。");
            case "vram_used_bytes", "util_percent", "memory_utilization" ->
                    List.of("打开 GPU 资源页，确认当前占用和活跃租约。",
                            "检查是否有异常任务或未纳管进程；必要时重新调度。",
                            "如持续超过阈值，联系值班评估扩容。");
            default -> List.of("打开 GPU 事件页，确认事件类型和影响范围。",
                    "检查对应 worker/container 日志。",
                    "如持续发生，联系值班处理并保留现场。");
        };
    }

    /** 状态文案。 */
    private static String statusLabel(GpuAlertContext ctx) {
        return resolved(ctx) ? "已恢复" : "需要处理";
    }

    /** 是否恢复。 */
    private static boolean resolved(GpuAlertContext ctx) {
        return "resolved".equalsIgnoreCase(ctx.status());
    }

    /** 级别文案。 */
    private static String severityLabel(String severity) {
        return switch (severity == null ? "" : severity) {
            case "critical" -> "严重";
            case "warning" -> "警告";
            case "info" -> "提示";
            default -> "告警";
        };
    }

    /** 状态图标：用颜色 emoji 兼容邮件客户端主题限制。 */
    private static String statusEmoji(GpuAlertContext ctx) {
        return resolved(ctx) ? "🟢" : severityEmoji(ctx.severity());
    }

    /** 级别图标。 */
    private static String severityEmoji(String severity) {
        return switch (severity == null ? "" : severity) {
            case "critical" -> "🔴";
            case "warning" -> "🟠";
            case "info" -> "🔵";
            default -> "⚪";
        };
    }

    /** 状态颜色。 */
    private static String statusColor(GpuAlertContext ctx) {
        return resolved(ctx) ? "#15803d" : severityColor(ctx.severity());
    }

    /** 级别颜色。 */
    private static String severityColor(String severity) {
        return switch (severity == null ? "" : severity) {
            case "critical" -> "#b91c1c";
            case "warning" -> "#b45309";
            default -> "#1d4ed8";
        };
    }

    /** 节点/GPU 展示。 */
    private static String targetLabel(GpuAlertContext ctx) {
        String target = blank(ctx.nodeId()) ? "GPU 节点" : ctx.nodeId();
        if (ctx.deviceIndex() != null) {
            target += " / GPU" + ctx.deviceIndex();
        }
        return target;
    }

    /** 持续时间。 */
    private static String durationText(GpuAlertContext ctx) {
        if (ctx.firedAt() == null) {
            return "未知";
        }
        OffsetDateTime end = ctx.resolvedAt() == null ? OffsetDateTime.now() : ctx.resolvedAt();
        long minutes = Math.max(0, Duration.between(ctx.firedAt(), end).toMinutes());
        if (minutes < 1) {
            return "不足 1 分钟";
        }
        long hours = minutes / 60;
        return hours > 0 ? String.format(Locale.ROOT, "%d 小时 %d 分钟", hours, minutes % 60)
                : minutes + " 分钟";
    }

    /** 解析展示时区。 */
    private static ZoneId resolveDisplayZone() {
        String tz = System.getenv("MAAS_TZ");
        if (tz == null || tz.isBlank()) {
            tz = System.getenv("TZ");
        }
        if (tz != null && !tz.isBlank()) {
            try {
                return ZoneId.of(tz.trim());
            } catch (RuntimeException ignored) {
                // 回退 JVM 默认
            }
        }
        return ZoneId.systemDefault();
    }

    /** 时间格式。 */
    private static String time(OffsetDateTime time) {
        return time == null ? "未知" : time.atZoneSameInstant(DISPLAY_ZONE).format(TIME);
    }

    /** HTML 转义。 */
    private static String esc(String value) {
        return value == null ? "" : HtmlUtils.htmlEscape(value);
    }

    /** 空值判断。 */
    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    /** 主题截断。 */
    private static String truncate(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max - 1) + "…";
    }
}
