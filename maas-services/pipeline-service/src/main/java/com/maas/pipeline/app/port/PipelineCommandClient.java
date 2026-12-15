/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.app.port;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.Map;

/**
 * 流水线阶段命令端口。
 *
 * <p>分层：app/port。封装对基座/数据集/训练/推理服务的动作调用。</p>
 */
public interface PipelineCommandClient {

    /** 触发基座拉取。 */
    JsonNode pullBaseModel(Long id);

    /** 拉取任务详情。 */
    JsonNode pullTask(Long taskId);

    /** 触发数据集导入。 */
    JsonNode importDataset(Long id);

    /** 导入任务详情。 */
    JsonNode importTask(Long taskId);

    /** 触发数据集扫描。 */
    JsonNode scanDataset(Long id);

    /** 扫描任务详情。 */
    JsonNode scanTask(Long taskId);

    /** 按名称查询训练任务。 */
    JsonNode trainingByName(String name);

    /** 创建训练任务。 */
    JsonNode createTraining(Map<String, Object> body);

    /** 训练任务详情。 */
    JsonNode trainingDetail(Long id);

    /** 重试训练任务。 */
    JsonNode retryTraining(Long id);

    /** 取消训练任务。 */
    JsonNode cancelTraining(Long id);

    /** 按来源训练任务查询制品。 */
    JsonNode artifactsBySourceJob(Long jobId);

    /** 按名称查询推理端点。 */
    JsonNode inferenceByName(String name);

    /** 创建推理端点。 */
    JsonNode createInference(Map<String, Object> body);

    /** 启动推理端点。 */
    JsonNode startInference(Long id);

    /** 推理端点详情。 */
    JsonNode inferenceDetail(Long id);

    /** 停止推理端点（保留记录）。 */
    JsonNode releaseInference(Long id);

    /** 按名称查询评测任务。 */
    JsonNode evalTaskByName(String name);

    /** 创建评测任务。 */
    JsonNode createEvalTask(Map<String, Object> body);

    /** 评测任务详情。 */
    JsonNode evalTaskDetail(Long id);

    /** 推理端点统计。 */
    JsonNode inferenceStats(Long endpointId);
}
