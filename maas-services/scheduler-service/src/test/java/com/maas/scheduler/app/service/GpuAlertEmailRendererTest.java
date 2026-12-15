/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.scheduler.app.service;

import java.time.OffsetDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 告警邮件渲染：主题、上下文、HTML 转义和恢复文案。 */
class GpuAlertEmailRendererTest {

    @Test
    void firingEmailContainsContextAndEscapesHtml() {
        GpuAlertContext ctx = context("firing", "<script>node</script>", null);
        String subject = GpuAlertEmailRenderer.subject(ctx);
        String text = GpuAlertEmailRenderer.text(ctx);
        String html = GpuAlertEmailRenderer.html(ctx);
        assertTrue(subject.contains("🟠 [GPU告警][警告][maas-m0]"));
        assertTrue(subject.contains("已知驻留未绑定租约"));
        assertTrue(text.contains("发生了什么"));
        assertTrue(text.contains("为什么需要关注"));
        assertTrue(text.contains("证据"));
        assertTrue(text.contains("imagegen-worker"));
        assertTrue(text.contains("建议处理"));
        assertTrue(html.contains("&lt;script&gt;node&lt;/script&gt;"));
        assertFalse(html.contains("<script>node</script>"));
        assertTrue(html.contains("http://127.0.0.1:18080/gpu/allocations"));
        assertTrue(html.contains("#b45309"), "HTML 使用警告色");
    }

    @Test
    void resolvedEmailSaysNoActionNeeded() {
        GpuAlertContext ctx = context("resolved", "node-1", OffsetDateTime.now());
        String subject = GpuAlertEmailRenderer.subject(ctx);
        String text = GpuAlertEmailRenderer.text(ctx);
        assertTrue(subject.startsWith("🟢 [已恢复]"));
        assertTrue(text.contains("无需操作"));
        assertTrue(text.contains("恢复时间"));
        assertTrue(GpuAlertEmailRenderer.html(ctx).contains("#15803d"), "恢复邮件使用绿色");
        assertTrue(text.matches("(?s).*恢复时间: \\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}.*"),
                "恢复时间按东八区展示");
    }

    @Test
    void auditEmailReusesHtmlLayout() {
        OffsetDateTime now = OffsetDateTime.now();
        List<String[]> facts = List.of(
                new String[]{"租约", "4"},
                new String[]{"空闲卸载", "8"},
                new String[]{"缓存淘汰", "1"});
        String subject = GpuAlertEmailRenderer.auditSubject(now);
        String text = GpuAlertEmailRenderer.auditText(now, facts);
        String html = GpuAlertEmailRenderer.auditHtml(now, facts);
        assertTrue(subject.startsWith("[GPU AUDIT]"));
        assertTrue(text.contains("GPU 运行审计摘要"));
        assertTrue(text.contains("空闲卸载: 8"));
        assertTrue(html.startsWith("<!doctype html>"));
        assertTrue(html.contains("GPU 运行审计摘要"));
        assertTrue(html.contains("空闲卸载"));
        assertTrue(html.contains("不代表故障告警"));
    }

    private static GpuAlertContext context(String status, String node, OffsetDateTime resolvedAt) {
        return new GpuAlertContext(123L, status, "warning", 910005L, "已知驻留未绑定租约",
                "known_resident_count", "1 次", "> 0 次", 300,
                OffsetDateTime.now().minusMinutes(5), resolvedAt, node, "host-1", 0,
                "节点 " + node + " 的 GPU0 检测到 imagegen-worker 常驻占用 37.5 GiB，但没有对应的 GPU 租约。",
                "GPU Governor 可能误判可分配显存，导致新任务排队或启动失败。",
                List.of(new GpuAlertContext.Evidence("worker", "imagegen-worker"),
                        new GpuAlertContext.Evidence("container", "maas-imagegen-worker")),
                List.of(new GpuAlertContext.Link("打开 GPU 租约页", "http://127.0.0.1:18080/gpu/allocations")),
                "maas-m0");
    }
}
