/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.assistant.domain.repository;

import com.maas.assistant.domain.entity.Conversation;
import com.maas.common.core.result.PageResult;

import java.time.OffsetDateTime;
import java.util.Optional;

/**
 * 会话仓储端口。
 *
 * <p>分层：domain 定义接口，infrastructure 用 MyBatis-Plus 实现（租户条件自动注入）。</p>
 */
public interface ConversationRepository {

    /**
     * 按 ID 查询（自动限定当前租户）。
     *
     * @param id 会话 ID
     * @return 会话，可空
     */
    Optional<Conversation> findById(Long id);

    /**
     * 新增并回填 ID。
     *
     * @param conversation 会话
     * @return 持久化后的会话
     */
    Conversation save(Conversation conversation);

    /**
     * 更新。
     *
     * @param conversation 会话
     */
    void update(Conversation conversation);

    /**
     * 分页查询（按最后消息时间倒序）。
     *
     * @param keyword 标题关键词，可空
     * @param from    起始时间，可空
     * @param to      结束时间，可空
     * @param page    页码，1-based
     * @param size    每页条数
     * @return 分页结果
     */
    PageResult<Conversation> page(String keyword, OffsetDateTime from, OffsetDateTime to,
                                  long page, long size);

    /**
     * 逻辑删除。
     *
     * @param id 会话 ID
     */
    void softDelete(Long id);
}
