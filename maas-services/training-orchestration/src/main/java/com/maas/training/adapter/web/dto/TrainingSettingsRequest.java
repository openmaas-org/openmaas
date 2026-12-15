/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/** 训练任务运行期设置更新请求（ADR-0009 运营）。分层：adapter/web。 */
@Schema(description = "训练任务设置")
public record TrainingSettingsRequest(
        @Schema(description = "是否自动重试") Boolean autoRetry,
        @Schema(description = "静默超时覆盖（秒，60~86400；0/空=按相位策略）") Integer heartbeatSeconds) {
}
