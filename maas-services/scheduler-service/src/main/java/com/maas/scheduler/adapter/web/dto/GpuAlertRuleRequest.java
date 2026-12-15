/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.scheduler.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * GPU 告警规则请求。
 *
 * @param name            规则名
 * @param metric          指标
 * @param operator        比较符
 * @param threshold       阈值
 * @param durationSeconds 持续秒
 * @param severity        级别
 * @param channel         通知渠道：webhook/wecom/email
 * @param target          通知目标（URL/邮箱）
 * @param scope           范围：all/node/device
 * @param scopeNodeId     范围节点
 * @param scopeDeviceIndex 范围卡序号
 * @param enabled         是否启用
 */
@Schema(description = "GPU 告警规则")
public record GpuAlertRuleRequest(String name, String metric, String operator, double threshold,
                                  Integer durationSeconds, String severity, String channel, String target,
                                  String scope, String scopeNodeId, Integer scopeDeviceIndex,
                                  Boolean enabled) {
}
