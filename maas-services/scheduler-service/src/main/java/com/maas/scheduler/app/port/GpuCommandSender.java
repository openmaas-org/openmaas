/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.scheduler.app.port;

import java.util.List;

/** 向节点 GPU agent 下发命令的端口（由 adapter/ws 实现）。 */
public interface GpuCommandSender {

    /**
     * 终止指定 GPU 上的进程。
     *
     * @param nodeId      节点
     * @param deviceIndex 卡序号
     * @param pids        进程
     * @param signal      信号（TERM/KILL）
     * @return 是否成功下发（节点在线）
     */
    boolean killProcess(String nodeId, int deviceIndex, List<Long> pids, String signal);
}
