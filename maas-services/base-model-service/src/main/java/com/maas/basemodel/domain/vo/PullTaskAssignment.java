/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.domain.vo;

import java.util.List;

/**
 * 拉取任务下发规格（领域值对象）。
 *
 * <p>分层：domain。app 层构造，adapter/ws 转换为 WS {@code TASK_ASSIGN.pullSpec}。</p>
 * <p>注意：镜像地址与续传不由协议下发（镜像取 puller 的 HF_ENDPOINT，续传按 targetUri 推导），
 * 此处 mirrorEndpoint 仅用于任务记录与展示。</p>
 *
 * @param taskId         任务 ID（字符串，等价于 WS taskId）
 * @param baseModelId    基模 ID
 * @param source         来源（hf/modelscope）
 * @param repoId         HF 仓库 ID
 * @param revision       版本/commit，可空
 * @param mirrorEndpoint 镜像地址快照，可空
 * @param targetUri      MinIO 目标前缀，形如 s3://maas-models/base-models/tenant-0/{id}/{rev}/
 * @param files          包含文件通配模式，空表示全部
 * @param excludePatterns 排除文件通配模式，可空
 * @param secretRef      Token 的 Secret 引用名，可空
 * @param timeoutSeconds 任务总超时秒数
 * @param pullerNodeId   指定拉取器节点 ID（空=自动分配）
 */
public record PullTaskAssignment(
        String taskId,
        Long baseModelId,
        String source,
        String repoId,
        String revision,
        String mirrorEndpoint,
        String targetUri,
        List<String> files,
        List<String> excludePatterns,
        String secretRef,
        int timeoutSeconds,
        String pullerNodeId) {
}
