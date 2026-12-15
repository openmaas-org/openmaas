/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.adapter.web.dto;

import com.maas.common.runtime.ws.WsPayloads;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;

import java.util.List;
import java.util.Map;

/** 组件部署请求。 */
@Schema(description = "组件部署请求")
public record ComponentDeployRequest(
        @Schema(description = "组件类型，如 model-ollama-worker") @NotBlank String role,
        @Schema(description = "实例名，如 infer-worker-1") @NotBlank String name,
        @Schema(description = "镜像名") @NotBlank String image,
        @Schema(description = "镜像标签") @NotBlank String tag,
        @Schema(description = "副本数") Integer replicas,
        @Schema(description = "环境变量") Map<String, String> env,
        @Schema(description = "端口") List<WsPayloads.ComponentPort> ports,
        @Schema(description = "资源限制") WsPayloads.ComponentResources resources,
        @Schema(description = "卷") List<String> volumes,
        @Schema(description = "重启策略") String restartPolicy,
        @Schema(description = "日志级别") String logLevel,
        @Schema(description = "容器命令/参数") List<String> command,
        @Schema(description = "特权容器（仅 buildkit 角色允许）") Boolean privileged) {
}
