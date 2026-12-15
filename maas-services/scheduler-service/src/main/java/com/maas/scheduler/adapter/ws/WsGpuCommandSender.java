/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.scheduler.adapter.ws;

import com.maas.scheduler.app.port.GpuCommandSender;
import java.util.List;
import org.springframework.stereotype.Component;

/** 经 /ws/gpu 会话下发 GPU 命令。 */
@Component
public class WsGpuCommandSender implements GpuCommandSender {

    private final GpuWebSocketEndpoint endpoint;

    public WsGpuCommandSender(GpuWebSocketEndpoint endpoint) {
        this.endpoint = endpoint;
    }

    @Override
    public boolean killProcess(String nodeId, int deviceIndex, List<Long> pids, String signal) {
        return endpoint.sendKillProcess(nodeId, deviceIndex, pids, signal);
    }
}
