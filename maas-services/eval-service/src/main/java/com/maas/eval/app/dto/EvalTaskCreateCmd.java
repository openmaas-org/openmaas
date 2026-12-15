/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.eval.app.dto;

import com.maas.eval.domain.vo.EvalType;

/**
 * 评测任务创建命令。
 *
 * @param name                 任务名
 * @param artifactId           制品 ID
 * @param inferenceInstanceId  推理实例 ID（在线评测 endpoint）
 * @param evalSetId            金标集 ID
 * @param evalType             评测类型
 * @param method               打分方法: exact/contains，可空用默认
 * @param threshold            门禁阈值，可空用默认
 */
public record EvalTaskCreateCmd(String name, Long artifactId, Long inferenceInstanceId,
                                Long evalSetId, EvalType evalType, String method, Double threshold) {
}
