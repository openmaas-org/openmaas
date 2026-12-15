/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.domain.vo;

import java.time.OffsetDateTime;

/**
 * 组件事件。
 *
 * @param type      事件类型（deploy/start/stop/restart/upgrade/uninstall/failed/removed）
 * @param detail    详情
 * @param actor     操作者
 * @param reason    原因（失败/变更）
 * @param createdAt 时间
 */
public record ComponentEvent(String type, String detail, String actor, String reason, OffsetDateTime createdAt) {
}
