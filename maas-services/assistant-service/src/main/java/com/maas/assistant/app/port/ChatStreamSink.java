/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.assistant.app.port;

import java.util.List;

/**
 * 对话流式事件输出端口。
 *
 * <p>分层：app/port。app 不依赖 web 类型，由 adapter 适配为 SSE。</p>
 */
public interface ChatStreamSink {

    /** 知识库参考来源。 */
    record Reference(String slug, String title) {
    }

    /**
     * 元信息（消息已受理）。
     *
     * @param messageId      用户消息 ID
     * @param conversationId 会话 ID
     */
    void meta(Long messageId, Long conversationId);

    /**
     * 增量内容。
     *
     * @param content 文本片段
     */
    void delta(String content);

    /**
     * 完成。
     *
     * @param messageId        助手消息 ID
     * @param promptTokens     提示 token 数
     * @param completionTokens 生成 token 数
     * @param latencyMs        调用耗时（毫秒）
     * @param references       参考来源（可空）
     */
    void done(Long messageId, int promptTokens, int completionTokens, long latencyMs,
              List<Reference> references);

    /**
     * 错误。
     *
     * @param code    错误码
     * @param message 错误信息
     */
    void error(String code, String message);
}
