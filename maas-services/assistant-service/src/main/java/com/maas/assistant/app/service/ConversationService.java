/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.assistant.app.service;

import com.maas.assistant.domain.entity.Conversation;
import com.maas.assistant.domain.entity.Message;
import com.maas.assistant.domain.repository.ConversationRepository;
import com.maas.assistant.domain.repository.MessageRepository;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.result.PageResult;
import com.maas.common.core.tenant.TenantContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 会话读服务：创建/列表/消息加载/删除。
 *
 * <p>分层：app。租户隔离由基础设施拦截器保证。</p>
 */
@Service
public class ConversationService {

    private final ConversationRepository conversationRepository;
    private final MessageRepository messageRepository;

    public ConversationService(ConversationRepository conversationRepository,
                               MessageRepository messageRepository) {
        this.conversationRepository = conversationRepository;
        this.messageRepository = messageRepository;
    }

    /**
     * 新建会话。
     *
     * @param title 标题，可空
     * @param model 模型名快照，可空
     * @return 新建会话
     */
    @Transactional
    public Conversation create(String title, String model) {
        Conversation conversation = new Conversation();
        conversation.setTenantId(TenantContext.getTenantId());
        conversation.setTitle(title == null || title.isBlank() ? "新会话" : title.trim());
        conversation.setModel(model);
        conversation.setMsgCount(0);
        return conversationRepository.save(conversation);
    }

    /**
     * 会话分页。
     *
     * @param keyword 标题关键词，可空
     * @param from    起始时间，可空
     * @param to      结束时间，可空
     * @param page    页码
     * @param size    每页条数
     * @return 分页结果
     */
    public PageResult<Conversation> list(String keyword, OffsetDateTime from, OffsetDateTime to,
                                         long page, long size) {
        return conversationRepository.page(keyword, from, to, page, size);
    }

    /**
     * 加载会话消息（某条之前，升序）。
     *
     * @param conversationId 会话 ID
     * @param beforeId       起始消息 ID（不含），可空
     * @param size           条数
     * @return 消息列表
     * @throws BizException 会话不存在 40400
     */
    public List<Message> messages(Long conversationId, Long beforeId, int size) {
        require(conversationId);
        return messageRepository.listBefore(conversationId, beforeId, size);
    }

    /**
     * 删除会话（软删）。
     *
     * @param conversationId 会话 ID
     * @throws BizException 会话不存在 40400
     */
    @Transactional
    public void delete(Long conversationId) {
        require(conversationId);
        conversationRepository.softDelete(conversationId);
    }

    private Conversation require(Long conversationId) {
        return conversationRepository.findById(conversationId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "会话不存在"));
    }
}
