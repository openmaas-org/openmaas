/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.scheduler.app.service;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * GPU 告警邮件上下文；触发时落库，恢复时复用。
 *
 * @param incidentId     告警事件 ID
 * @param status         状态：firing/resolved
 * @param severity       级别：info/warning/critical
 * @param ruleId         规则 ID
 * @param ruleName       规则名
 * @param metric         指标
 * @param currentValue   格式化后的当前值
 * @param threshold      格式化后的阈值表达式
 * @param durationSeconds 规则持续窗口（秒）
 * @param firedAt        首次触发时间
 * @param resolvedAt     恢复时间，可空
 * @param nodeId         节点 ID
 * @param hostname       主机名，可空
 * @param deviceIndex    卡序号，可空
 * @param summary        人话摘要
 * @param impact         影响说明
 * @param evidence       证据列表
 * @param links          处置链接
 * @param environment    环境标识，可空
 */
public record GpuAlertContext(
        long incidentId,
        String status,
        String severity,
        long ruleId,
        String ruleName,
        String metric,
        String currentValue,
        String threshold,
        int durationSeconds,
        OffsetDateTime firedAt,
        OffsetDateTime resolvedAt,
        String nodeId,
        String hostname,
        Integer deviceIndex,
        String summary,
        String impact,
        List<Evidence> evidence,
        List<Link> links,
        String environment) {

    /** 证据行。 */
    public record Evidence(String label, String value) {
    }

    /** 处置链接。 */
    public record Link(String label, String url) {
    }

    /** 生成恢复上下文。 */
    public GpuAlertContext resolved(OffsetDateTime at) {
        return new GpuAlertContext(incidentId, "resolved", severity, ruleId, ruleName, metric,
                currentValue, threshold, durationSeconds, firedAt, at, nodeId, hostname, deviceIndex,
                summary, "告警已恢复，无需处理。如需复盘，请查看事件时间线。",
                evidence == null ? List.of() : evidence,
                links == null ? List.of() : links, environment);
    }
}
