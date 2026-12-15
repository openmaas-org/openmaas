/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.domain.vo;

import java.time.OffsetDateTime;

/**
 * 基础镜像拉取日志。
 *
 * @param id          主键
 * @param baseImageId 基础镜像 ID
 * @param taskId      拉取任务 ID
 * @param attempt     第几次尝试（从 1 起）
 * @param level       级别（INFO/WARN/ERROR）
 * @param message     内容
 * @param source      执行器标识
 * @param createdAt   时间
 */
public record ImagePullLog(Long id, Long baseImageId, Long taskId, int attempt, String level,
                           String message, String source, OffsetDateTime createdAt) {
}
