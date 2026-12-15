/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.maas.chat.infrastructure.persistence.po.ConversationPO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.OffsetDateTime;
import java.util.List;

/** 会话 Mapper；序号分配使用行级原子更新。 */
@Mapper
public interface ConversationMapper extends BaseMapper<ConversationPO> {

    /**
     * 分配下一个消息序号，并刷新消息计数/最后消息时间。
     *
     * @param conversationId 会话 ID
     * @param tenantId       租户 ID
     * @return 新消息序号
     */
    @InterceptorIgnore(tenantLine = "true")
    @Select("""
            UPDATE chat_conversation
               SET last_message_seq = last_message_seq + 1,
                   msg_count = msg_count + 1,
                   last_message_at = now(),
                   updated_at = now()
             WHERE id = #{conversationId}
               AND tenant_id = #{tenantId}
               AND deleted = 0
            RETURNING last_message_seq
            """)
    Long nextMessageSeq(@Param("conversationId") Long conversationId,
                        @Param("tenantId") Long tenantId);

    /**
     * 分配下一个 durable 事件序号。
     *
     * @param conversationId 会话 ID
     * @param tenantId       租户 ID
     * @return 新事件序号
     */
    @InterceptorIgnore(tenantLine = "true")
    @Select("""
            UPDATE chat_conversation
               SET last_event_seq = last_event_seq + 1,
                   updated_at = now()
             WHERE id = #{conversationId}
               AND tenant_id = #{tenantId}
               AND deleted = 0
            RETURNING last_event_seq
            """)
    Long nextEventSeq(@Param("conversationId") Long conversationId,
                      @Param("tenantId") Long tenantId);

    /**
     * 锁住会话行，用于串行化同一会话的提交。
     *
     * @param conversationId 会话 ID
     * @param tenantId       租户 ID
     * @return 会话
     */
    @InterceptorIgnore(tenantLine = "true")
    @Select("SELECT * FROM chat_conversation WHERE id = #{conversationId} AND tenant_id = #{tenantId} AND deleted = 0 FOR UPDATE")
    ConversationPO selectForUpdate(@Param("conversationId") Long conversationId,
                                   @Param("tenantId") Long tenantId);

    /**
     * 查询超过保留期的会话（跨租户清理用）。
     *
     * @param cutoff 截止时间
     * @param limit  单批数量
     * @return 会话
     */
    @InterceptorIgnore(tenantLine = "true")
    @Select("""
            SELECT * FROM chat_conversation
             WHERE COALESCE(last_message_at, created_at) < #{cutoff}
             ORDER BY COALESCE(last_message_at, created_at)
             LIMIT #{limit}
            """)
    List<ConversationPO> selectExpiredForCleanup(@Param("cutoff") OffsetDateTime cutoff,
                                                 @Param("limit") int limit);

    /**
     * 查询机器人会话中没有用户发言的“空会话”。
     *
     * @param tenantId 租户 ID
     * @param ownerUserId 会话所有者
     * @return 会话 ID
     */
    @InterceptorIgnore(tenantLine = "true")
    @Select("""
            SELECT c.id
              FROM chat_conversation c
             WHERE c.tenant_id = #{tenantId}
               AND c.owner_user_id = #{ownerUserId}
               AND c.kind = 'BOT'
               AND c.deleted = 0
               AND NOT EXISTS (
                   SELECT 1 FROM chat_message m
                    WHERE m.conversation_id = c.id
                      AND m.role = 'user'
                      AND m.deleted = 0
               )
            """)
    List<Long> selectEmptyBotConversationIds(@Param("tenantId") Long tenantId,
                                             @Param("ownerUserId") Long ownerUserId);

    /**
     * 查询当前用户最近删除的机器人会话。
     *
     * @param tenantId 租户 ID
     * @param ownerUserId 会话所有者
     * @return 已删除会话
     */
    @InterceptorIgnore(tenantLine = "true")
    @Select("""
            SELECT * FROM chat_conversation
             WHERE tenant_id = #{tenantId}
               AND owner_user_id = #{ownerUserId}
               AND kind = 'BOT'
               AND deleted = 1
             ORDER BY updated_at DESC
             LIMIT 50
            """)
    List<ConversationPO> selectDeletedBotConversations(@Param("tenantId") Long tenantId,
                                                       @Param("ownerUserId") Long ownerUserId);

    /**
     * 恢复逻辑删除的机器人会话。
     *
     * @param conversationId 会话 ID
     * @param tenantId 租户 ID
     * @param ownerUserId 会话所有者
     * @return 更新行数
     */
    @InterceptorIgnore(tenantLine = "true")
    @Update("""
            UPDATE chat_conversation
               SET deleted = 0, updated_at = now()
             WHERE id = #{conversationId}
               AND tenant_id = #{tenantId}
               AND owner_user_id = #{ownerUserId}
               AND kind = 'BOT'
               AND deleted = 1
            """)
    int restoreBotConversation(@Param("conversationId") Long conversationId,
                               @Param("tenantId") Long tenantId,
                               @Param("ownerUserId") Long ownerUserId);
}
