/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.assistant.domain.repository;

import com.maas.assistant.domain.entity.Message;

import java.util.List;

/**
 * 消息仓储端口。
 *
 * <p>分层：domain 定义接口，infrastructure 用 MyBatis-Plus 实现（租户条件自动注入）。</p>
 */
public interface MessageRepository {

    /**
     * 查询会话最近 N 条消息（升序返回，用于模型上下文）。
     *
     * @param conversationId 会话 ID
     * @param limit          条数上限
     * @return 消息列表（时间升序）
     */
    List<Message> listRecent(Long conversationId, int limit);

    /**
     * 分页加载某条消息之前的消息（升序返回，用于历史滚动加载）。
     *
     * @param conversationId 会话 ID
     * @param beforeId       起始消息 ID（不含），可空=从最新开始
     * @param size           条数
     * @return 消息列表（时间升序）
     */
    List<Message> listBefore(Long conversationId, Long beforeId, int size);

    /**
     * 新增并回填 ID。
     *
     * @param message 消息
     * @return 持久化后的消息
     */
    Message save(Message message);
}
