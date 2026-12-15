/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.scheduler.adapter.web.dto;

import java.time.OffsetDateTime;
import java.util.Map;

/**
 * GPU 任务上下文摘要：管理员可据此判断“正在做什么”和“做到哪一步”。
 *
 * @param kind      任务类型：imagegen/compress 等
 * @param title     人话标题
 * @param subtitle  输入/目标摘要
 * @param phase     任务阶段
 * @param progress  进度 0-100，未知为空
 * @param startedAt 任务开始时间
 * @param updatedAt 最近更新时间
 * @param refUrl    任务详情链接，可空
 * @param facts     安全白名单事实字段
 * @param actualVramMb 当前实际显存 MiB
 * @param peakVramMb   峰值显存 MiB
 * @param finishedAt   任务结束时间
 */
public record GpuTaskContext(
        String kind,
        String title,
        String subtitle,
        String phase,
        Integer progress,
        OffsetDateTime startedAt,
        OffsetDateTime updatedAt,
        String refUrl,
        Map<String, String> facts,
        Long actualVramMb,
        Long peakVramMb,
        OffsetDateTime finishedAt) {
}
