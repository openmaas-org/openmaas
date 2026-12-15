/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 运行中作业控制请求（就地冻结 / 学习率覆盖）。
 *
 * <p>分层：adapter/web。training-orchestration 内部调用；由 node-service 构造受控 shell 写入
 * 作业容器内控制文件（不暴露任意命令执行）。</p>
 *
 * @param nodeId 目标节点（必填）
 * @param target 控制类型：freeze|hp
 * @param paused 冻结开关（target=freeze）
 * @param lr     学习率（target=hp）
 */
@Schema(description = "作业控制请求")
public record NodeJobControlRequest(
        @Schema(description = "目标节点 ID") String nodeId,
        @Schema(description = "控制类型 freeze|hp") String target,
        @Schema(description = "冻结开关") Boolean paused,
        @Schema(description = "学习率") Double lr) {
}
