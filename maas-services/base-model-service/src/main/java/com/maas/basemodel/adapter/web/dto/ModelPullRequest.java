/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 触发基模拉取请求；字段为空时回落到基模注册值。
 *
 * <p>分层：adapter/web。</p>
 */
@Schema(description = "触发基模拉取请求")
public record ModelPullRequest(
        @Schema(description = "来源: hf/modelscope，默认取基模注册值", example = "hf") @Size(max = 16) String source,
        @Schema(description = "仓库 ID（HF: Org/Model；ModelScope: Org/Model），为空取基模注册值") @Size(max = 256) String repoId,
        @Schema(description = "版本/commit，为空取基模注册值") @Size(max = 64) String revision,
        @Schema(description = "包含文件通配模式，为空表示全部", example = "[\"*.json\",\"*.safetensors\"]")
        List<@Size(max = 128) String> files,
        @Schema(description = "排除文件通配模式，可空", example = "[\"*.bin\",\"*.h5\"]")
        List<@Size(max = 128) String> excludePatterns,
        @Schema(description = "来源端点覆盖（ModelScope 可空，默认取环境变量）", example = "https://modelscope.cn")
        @Size(max = 256) String endpoint,
        @Schema(description = "Token 的 Secret 引用名，不下发明文", example = "hf-token")
        @Size(max = 128) String secretRef,
        @Schema(description = "任务总超时秒数，默认 86400", example = "86400") @Positive Integer timeoutSeconds,
        @Schema(description = "指定拉取器节点 ID（空=自动分配）", example = "puller-1") @Size(max = 128) String pullerNodeId) {
}
