/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.scheduler.adapter.web.dto;

import java.time.OffsetDateTime;
import java.util.Map;

/**
 * 运行时任务上下文上报请求。
 *
 * @param taskId       任务 ID
 * @param runtimeType  运行时类型
 * @param workerId     worker ID
 * @param kind         任务类型
 * @param title        人话标题
 * @param subtitle     输入/目标摘要
 * @param phase        当前阶段
 * @param progress     进度 0-100
 * @param actualVramMb 当前实际显存 MiB
 * @param peakVramMb   峰值显存 MiB
 * @param startedAt    任务开始时间
 * @param finishedAt   任务结束时间，可空
 * @param refUrl       任务详情链接
 * @param metadata     安全白名单摘要
 */
public record GpuTaskContextRequest(
        String taskId,
        String runtimeType,
        String workerId,
        String kind,
        String title,
        String subtitle,
        String phase,
        Integer progress,
        Long actualVramMb,
        Long peakVramMb,
        OffsetDateTime startedAt,
        OffsetDateTime finishedAt,
        String refUrl,
        Map<String, String> metadata) {
}
