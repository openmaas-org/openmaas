/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.app.port;

import java.util.List;
import java.util.function.Consumer;

/** OpenAI 兼容对话客户端端口。 */
public interface ChatLlmClient {

    /**
     * 流式生成。
     *
     * @param messages 消息列表
     * @param options  模型参数
     * @param onDelta  增量回调
     * @return 调用结果
     */
    ChatLlmResult stream(List<ChatLlmMessage> messages, ChatLlmOptions options,
                         Consumer<String> onDelta);
}
