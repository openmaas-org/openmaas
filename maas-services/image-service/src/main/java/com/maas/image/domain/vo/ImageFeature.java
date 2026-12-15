/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.domain.vo;

/**
 * 镜像 AI 特征。
 *
 * @param id        主键
 * @param profileId 档案 ID
 * @param key       特征键（python/cuda/pytorch/role/accelerator）
 * @param value     特征值（3.12/12.1/2.4.0/training…）
 * @param kind      类型（runtime/framework/role/accelerator）
 * @param source    来源生态
 */
public record ImageFeature(Long id, Long profileId, String key, String value, String kind, String source) {
}
