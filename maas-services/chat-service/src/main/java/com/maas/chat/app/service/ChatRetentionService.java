/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.app.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.maas.chat.infrastructure.persistence.mapper.AttachmentMapper;
import com.maas.chat.infrastructure.persistence.mapper.ConversationMapper;
import com.maas.chat.infrastructure.persistence.po.AttachmentPO;
import com.maas.chat.infrastructure.persistence.po.ConversationPO;
import com.maas.common.core.tenant.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.List;

/** 会话/消息/附件保留期清理。 */
@Service
public class ChatRetentionService {

    private static final Logger log = LoggerFactory.getLogger(ChatRetentionService.class);

    private final ConversationMapper conversationMapper;
    private final AttachmentMapper attachmentMapper;
    private final ChatAttachmentService attachmentService;
    private final JdbcTemplate jdbcTemplate;
    private final boolean enabled;
    private final int retentionDays;
    private final int batchSize;

    public ChatRetentionService(ConversationMapper conversationMapper,
                                AttachmentMapper attachmentMapper,
                                ChatAttachmentService attachmentService,
                                JdbcTemplate jdbcTemplate,
                                @Value("${maas.chat.retention-cleanup-enabled:true}") boolean enabled,
                                @Value("${maas.chat.retention-days:30}") int retentionDays,
                                @Value("${maas.chat.retention-cleanup-batch:50}") int batchSize) {
        this.conversationMapper = conversationMapper;
        this.attachmentMapper = attachmentMapper;
        this.attachmentService = attachmentService;
        this.jdbcTemplate = jdbcTemplate;
        this.enabled = enabled;
        this.retentionDays = Math.max(0, retentionDays);
        this.batchSize = Math.max(1, batchSize);
    }

    /** 定时清理过期会话。 */
    @Scheduled(initialDelayString = "${maas.chat.retention-cleanup-initial-delay-ms:60000}",
            fixedDelayString = "${maas.chat.retention-cleanup-interval-ms:21600000}")
    public void cleanup() {
        if (!enabled) {
            return;
        }
        OffsetDateTime cutoff = OffsetDateTime.now().minusDays(retentionDays);
        List<ConversationPO> rows = conversationMapper.selectExpiredForCleanup(cutoff, batchSize);
        int deleted = 0;
        for (ConversationPO conversation : rows) {
            try {
                long tenantId = conversation.getTenantId();
                TenantContext.set(tenantId);
                Long active = jdbcTemplate.queryForObject(
                        "SELECT count(*) FROM chat.chat_turn WHERE tenant_id=? AND conversation_id=? "
                                + "AND status IN ('accepted','running','tts_queued')",
                        Long.class, tenantId, conversation.getId());
                if (active != null && active > 0) {
                    continue;
                }
                Long delegating = jdbcTemplate.queryForObject(
                        "SELECT count(*) FROM chat.chat_delegation WHERE tenant_id=? AND conversation_id=? "
                                + "AND status='ACTIVE'",
                        Long.class, tenantId, conversation.getId());
                if (delegating != null && delegating > 0) {
                    continue;
                }
                List<AttachmentPO> attachments = attachmentMapper.selectList(
                        new QueryWrapper<AttachmentPO>()
                                .eq("tenant_id", tenantId)
                                .eq("conversation_id", conversation.getId()));
                for (AttachmentPO attachment : attachments) {
                    attachmentService.delete(attachment);
                }
                jdbcTemplate.update("DELETE FROM chat.chat_image_task WHERE tenant_id=? AND conversation_id=?",
                        tenantId, conversation.getId());
                jdbcTemplate.update("DELETE FROM chat.chat_turn_event WHERE tenant_id=? AND conversation_id=?",
                        tenantId, conversation.getId());
                jdbcTemplate.update("DELETE FROM chat.chat_turn WHERE tenant_id=? AND conversation_id=?",
                        tenantId, conversation.getId());
                jdbcTemplate.update("DELETE FROM chat.chat_message_translation WHERE tenant_id=? AND conversation_id=?",
                        tenantId, conversation.getId());
                jdbcTemplate.update("DELETE FROM chat.chat_message WHERE tenant_id=? AND conversation_id=?",
                        tenantId, conversation.getId());
                jdbcTemplate.update("DELETE FROM chat.chat_delegation WHERE tenant_id=? AND conversation_id=?",
                        tenantId, conversation.getId());
                jdbcTemplate.update("DELETE FROM chat.chat_draft_audit WHERE tenant_id=? AND conversation_id=?",
                        tenantId, conversation.getId());
                jdbcTemplate.update("DELETE FROM chat.chat_conversation WHERE tenant_id=? AND id=?",
                        tenantId, conversation.getId());
                deleted++;
            } catch (Exception ex) {
                log.warn("[CHAT RETENTION] cleanup failed conversation={}: {}",
                        conversation.getId(), ex.getMessage());
            } finally {
                TenantContext.clear();
            }
        }
        if (deleted > 0) {
            log.info("[CHAT RETENTION] removed {} conversations (retentionDays={})",
                    deleted, retentionDays);
        }
    }
}
