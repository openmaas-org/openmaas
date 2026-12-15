/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.app.port;

/** 对话事件发布端口（app 不依赖具体 SSE 实现）。 */
public interface ChatEventPublisher {

    /**
     * 发布事件。
     *
     * @param event 事件
     */
    void publish(ChatEvent event);
}
