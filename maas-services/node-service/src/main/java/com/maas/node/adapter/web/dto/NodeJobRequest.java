/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.adapter.web.dto;

import com.maas.common.runtime.ws.WsPayloads;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;
import java.util.Map;

/** 节点作业下发请求（内部，供 training-orchestration 调用，P3-3c）。 */
@Schema(description = "节点作业下发请求")
public record NodeJobRequest(
        @Schema(description = "训练任务 ID（作为 componentId/label）") String jobId,
        @Schema(description = "目标节点 ID（空=自动选首个在线节点）") String nodeId,
        @Schema(description = "作业规格") Spec spec) {

    /** 作业规格。 */
    @Schema(description = "作业规格")
    public record Spec(
            @Schema(description = "镜像") String image,
            @Schema(description = "标签") String tag,
            @Schema(description = "容器命令/参数") List<String> command,
            @Schema(description = "环境变量") Map<String, String> env,
            @Schema(description = "卷") List<String> volumes,
            @Schema(description = "资源限制") WsPayloads.ComponentResources resources) {
    }
}
