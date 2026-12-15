/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.adapter.web.dto;

import java.util.List;

/**
 * 构建依赖视图。
 *
 * @param baseImage      规约 baseImage
 * @param repository     依赖仓库
 * @param digests        锁定摘要
 * @param producerId     上游构建任务 ID（可空）
 * @param producerStatus 上游任务状态（可空）
 */
public record BuildDependencyResponse(String baseImage, String repository, List<String> digests,
                                      Long producerId, String producerStatus) {
}
