/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.assistant.app.port;

import java.util.List;
import java.util.function.Consumer;

/**
 * 大模型客户端端口（OpenAI 兼容，流式）。
 *
 * <p>分层：app/port 定义契约，infrastructure 实现具体 HTTP 调用。</p>
 */
public interface LlmClient {

    /**
     * 流式对话。
     *
     * @param messages 消息列表（含历史）
     * @param options  调用参数
     * @param onDelta  增量内容回调（每段调用一次）
     * @return 调用统计
     * @throws LlmException 调用失败
     */
    LlmResult stream(List<LlmMessage> messages, LlmOptions options, Consumer<String> onDelta);

    /** 大模型调用异常。 */
    class LlmException extends RuntimeException {

        /**
         * 构造。
         *
         * @param message 错误信息
         */
        public LlmException(String message) {
            super(message);
        }

        /**
         * 构造。
         *
         * @param message 错误信息
         * @param cause   原因
         */
        public LlmException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
