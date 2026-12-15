/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

/**
 * 启动流水线请求。
 *
 * <p>分层：adapter/web。</p>
 *
 * @param preflightSnapshotId 预检快照 ID
 * @param confirmWarnings 兼容字段；警告不阻断启动
 */
@Schema(description = "启动流水线")
public record PipelineRunStartRequest(
        @Schema(description = "预检快照 ID") @NotNull Long preflightSnapshotId,
        @Schema(description = "兼容字段，预检警告不阻断启动") Boolean confirmWarnings) {
}
