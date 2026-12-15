/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 动态超参调整请求（安全子集：learning_rate）。
 *
 * <p>分层：adapter/web。</p>
 *
 * @param learningRate 新学习率
 */
@Schema(description = "动态超参调整请求")
public record HyperparamsPatchRequest(
        @Schema(description = "学习率", example = "0.0001") Double learningRate) {
}
