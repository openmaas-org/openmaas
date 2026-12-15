/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 训练配置校验结果项。
 *
 * @param step    校验步骤标识
 * @param level   级别：ok/warn/error
 * @param code    错误码（error 时，如 42202/42203/42204），可空
 * @param message 说明
 */
@Schema(description = "训练配置校验结果项")
public record TrainingValidationIssue(
        @Schema(description = "步骤") String step,
        @Schema(description = "级别: ok/warn/error") String level,
        @Schema(description = "错误码") Integer code,
        @Schema(description = "说明") String message) {
}
