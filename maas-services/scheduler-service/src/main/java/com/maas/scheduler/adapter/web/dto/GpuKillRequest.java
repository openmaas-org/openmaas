/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.scheduler.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * GPU 进程终止请求。
 *
 * @param nodeId      节点
 * @param deviceIndex 卡序号
 * @param pids        进程 PID 列表
 * @param signal      信号（TERM/KILL，默认 TERM）
 */
@Schema(description = "GPU 进程终止请求")
public record GpuKillRequest(String nodeId, Integer deviceIndex, List<Long> pids, String signal) {
}
