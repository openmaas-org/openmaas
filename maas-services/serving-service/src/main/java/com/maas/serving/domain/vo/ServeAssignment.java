/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.domain.vo;

/**
 * inference worker / inference-worker 下发规格（领域值对象）。
 *
 * @param taskId      任务 ID（= 实例/端点 ID）
 * @param endpointId  端点 ID（inference-worker 回显）
 * @param nodeId      目标运行时节点，可空=自动选择
 * @param modelUri    模型（基座）MinIO 地址
 * @param engine      后端（vllm/transformers/ollama/tgi）
 * @param port        监听端口
 * @param gpuCount    GPU 卡数，可空
 * @param configJson  推理参数 JSON，可空
 * @param adapterUri  LoRA 适配器 MinIO 地址，可空（有则为 ADAPTER/LoRA 推理）
 * @param modelChecksum 基模/模型 checksum，可空（用于内容寻址缓存）
 * @param adapterChecksum 适配器 checksum，可空
 * @param loraName    LoRA 名称，可空
 * @param precision   推理精度，可空
 * @param device      设备，可空
 * @param maxLoras    最大并发 LoRA 数，可空
 * @param maxLoraRank 最大 LoRA rank，可空
 * @param dryRun      是否 dry-run
 * @param idleTtlSeconds 空闲卸载阈值（秒，0=禁用；M2）
 * @param gpuMemoryUtil 显存利用率（0.05~0.95，可空=运行时默认；仅 vLLM 生效）
 * @param gpuMemoryMb 端点显存预算（MiB，可空=运行时默认；Ollama 生效）
 * @param maxModelLen 最大上下文长度（>=128，可空=模型默认）
 */
public record ServeAssignment(
        String taskId,
        String endpointId,
        String nodeId,
        String modelUri,
        String engine,
        int port,
        Integer gpuCount,
        String configJson,
        String adapterUri,
        String modelChecksum,
        String adapterChecksum,
        String loraName,
        String precision,
        String device,
        Integer maxLoras,
        Integer maxLoraRank,
        Boolean dryRun,
        Double idleTtlSeconds,
        Double gpuMemoryUtil,
        Integer gpuMemoryMb,
        Integer maxModelLen) {
}
