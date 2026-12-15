/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

/** 引擎部署请求（P2：后端镜像选择与部署）。 */
@Schema(description = "引擎部署请求")
public record EngineDeployRequest(
        @Schema(description = "基座模型 ID") @NotNull Long modelId,
        @Schema(description = "模型在节点上的本地路径（约定 /models/<name>；缺省用 name 推导）") String modelPath,
        @Schema(description = "实例名（缺省 engineId-modelId）") String name,
        @Schema(description = "上下文长度（缺省用模型默认）") Integer contextLength,
        @Schema(description = "显存占用比例（缺省 0.9）") Double gpuMemoryUtilization,
        @Schema(description = "最大序列长度（缺省用模型上下文）") Integer maxModelLen,
        @Schema(description = "张量并行度（缺省 1）") Integer tensorParallelSize,
        @Schema(description = "监听端口（缺省用清单默认）") Integer port,
        @Schema(description = "GPU 数（缺省按后端推断）") Integer gpuCount) {
}
