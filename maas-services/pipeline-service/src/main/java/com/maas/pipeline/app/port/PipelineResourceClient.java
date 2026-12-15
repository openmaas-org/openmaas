/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.app.port;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * 流水线预检资源读取端口。
 *
 * <p>分层：app/port。只读取资源与运行时状态，不修改其他服务。</p>
 */
public interface PipelineResourceClient {

    /** 查询基座。 */
    JsonNode baseModel(Long id);

    /** 查询数据集。 */
    JsonNode dataset(Long id);

    /** 查询制品。 */
    JsonNode artifact(Long id);

    /** 查询训练运行时节点。 */
    JsonNode trainingRuntimeNodes();

    /** 查询推理运行时节点。 */
    JsonNode servingRuntimeNodes();

    /** 查询推理引擎能力。 */
    JsonNode inferenceCapabilities();

    /** 解析训练运行时镜像。 */
    JsonNode resolveTrainingImage(String method, String trainerId, String nodeId, String arch);

    /** 查询训练任务。 */
    JsonNode trainingJob(Long id);

    /** 查询推理端点。 */
    JsonNode inferenceEndpoint(Long id);

    /** 查询评测任务。 */
    JsonNode evalTask(Long id);

    /** 查询节点。 */
    JsonNode node(String nodeId);

    /** 查询节点列表。 */
    JsonNode nodes();

    /** 查询 GPU 最新快照。 */
    JsonNode gpuLatest();

    /** 查询 GPU 租约/实际占用总览。 */
    JsonNode gpuUsage();

    /** 查询 GPU 任务分配。 */
    JsonNode gpuAllocations();
}
