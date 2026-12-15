/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.scheduler.adapter.web.dto;

import com.maas.common.gpu.GpuLeaseResponse;

import java.util.List;

/**
 * GPU Governor 状态快照。
 *
 * @param nodes GPU 节点
 * @param activeLeases 活跃租约
 * @param releasingLeases 释放对账中租约
 * @param orphanedLeases 孤儿租约
 * @param queuedLeases 排队租约
 * @param queueDepth 队列长度
 */
public record GpuGovernorStatusResponse(
        List<GpuResponses.NodeView> nodes,
        List<GpuLeaseResponse> activeLeases,
        List<GpuLeaseResponse> releasingLeases,
        List<GpuLeaseResponse> orphanedLeases,
        List<GpuLeaseResponse> queuedLeases,
        int queueDepth) {
}
