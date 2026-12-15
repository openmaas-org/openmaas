/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.common.runtime.ws;

/**
 * WS 控制面消息类型（见 docs/protocol/ws-message-schema.json）。
 */
public enum WsMessageType {
    AUTH,
    AUTH_ACK,
    NODE_REGISTER,
    NODE_STATUS,
    PING,
    PONG,
    TASK_ASSIGN,
    TASK_ACK,
    TASK_PROGRESS,
    TASK_SNAPSHOT,
    TASK_LOG,
    TASK_RESULT,
    TASK_ERROR,
    TASK_CANCEL,
    CONFIG_UPDATE,
    GPU_REGISTER,
    GPU_REPORT,
    GPU_REPORT_ACK,
    GPU_KILL_PROCESS,
    GPU_KILL_RESULT,
    NODE_AGENT_REGISTER,
    NODE_AGENT_HEARTBEAT,
    COMPONENT_STATUS,
    COMPONENT_LOG,
    NODE_CMD,
    NODE_CMD_ACK,
    NODE_CMD_RESULT
}
