/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.scheduler.app.service;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 定时 GPU 审计摘要投递：通过已有告警渠道推送当前租约/告警/未纳管摘要。
 *
 * <p>默认关闭；不生成附件，避免绕过现有 SMTP/Webhook 配置边界。</p>
 */
@Component
public class GpuAuditReportJob {

    /** 日志。 */
    private static final Logger log = LoggerFactory.getLogger(GpuAuditReportJob.class);
    /** 可观测性汇总。 */
    private final GpuObservabilityService observabilityService;
    /** 未纳管用量。 */
    private final GpuUsageService usageService;
    /** 通知渠道。 */
    private final GpuAlertNotifier notifier;
    /** 是否启用。 */
    private final boolean enabled;
    /** 通知渠道类型。 */
    private final String channel;
    /** 通知目标。 */
    private final String target;

    public GpuAuditReportJob(
            GpuObservabilityService observabilityService, GpuUsageService usageService,
            GpuAlertNotifier notifier,
            @Value("${maas.gpu.audit.report.enabled:false}") boolean enabled,
            @Value("${maas.gpu.audit.report.channel:wecom}") String channel,
            @Value("${maas.gpu.audit.report.target:}") String target) {
        this.observabilityService = observabilityService;
        this.usageService = usageService;
        this.notifier = notifier;
        this.enabled = enabled;
        this.channel = channel;
        this.target = target;
    }

    /** 每日审计摘要。 */
    @Scheduled(cron = "${maas.gpu.audit.report.cron:0 5 8 * * *}")
    public void send() {
        if (!enabled) {
            return;
        }
        var summary = observabilityService.summary(0L, 24);
        var usage = usageService.usage();
        long knownResident = usage.unmanaged().stream()
                .filter(item -> "RESIDENT_UNLEASED".equals(item.managedStatus())).count();
        long unmanaged = usage.unmanaged().stream()
                .filter(item -> !"RESIDENT_UNLEASED".equals(item.managedStatus())).count();
        OffsetDateTime now = OffsetDateTime.now();
        List<String[]> facts = new ArrayList<>();
        facts.add(new String[]{"租约", String.valueOf(summary.leases().total())});
        facts.add(new String[]{"排队", String.valueOf(summary.leases().queued())});
        facts.add(new String[]{"释放确认中", String.valueOf(summary.leases().releasing())});
        facts.add(new String[]{"需确认", String.valueOf(summary.leases().orphaned())});
        facts.add(new String[]{"已知驻留", String.valueOf(knownResident)});
        facts.add(new String[]{"未纳管", String.valueOf(unmanaged)});
        facts.add(new String[]{"空闲卸载", String.valueOf(summary.idleUnloads())});
        facts.add(new String[]{"Guard 卸载", String.valueOf(summary.guardUnloads())});
        facts.add(new String[]{"缓存淘汰", String.valueOf(summary.cacheEvictions())});
        facts.add(new String[]{"释放差异", String.valueOf(summary.observedMismatches())});
        notifier.notifyAudit(channel, target, GpuAlertEmailRenderer.auditSubject(now),
                GpuAlertEmailRenderer.auditText(now, facts),
                GpuAlertEmailRenderer.auditHtml(now, facts));
        log.info("[GPU AUDIT REPORT] sent channel={} targetSet={}", channel,
                target != null && !target.isBlank());
    }
}
