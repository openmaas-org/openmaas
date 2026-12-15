/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.adapter.web;

import com.maas.chat.adapter.web.dto.ConversationLanguageSettingsRequest;
import com.maas.chat.adapter.web.dto.ConversationView;
import com.maas.chat.adapter.web.dto.CreateConversationRequest;
import com.maas.chat.adapter.web.dto.DeletedConversationView;
import com.maas.chat.adapter.web.dto.EmptyCleanupView;
import com.maas.chat.adapter.web.dto.HumanConversationRequest;
import com.maas.chat.adapter.web.dto.HumanMessageRequest;
import com.maas.chat.adapter.web.dto.MessageView;
import com.maas.chat.adapter.web.dto.ReadRequest;
import com.maas.chat.app.service.ChatConversationService;
import com.maas.chat.app.service.ChatTranslationService;
import com.maas.chat.app.support.CurrentUser;
import com.maas.common.core.result.PageResult;
import com.maas.common.core.result.Result;
import com.maas.common.core.tenant.TenantContext;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 会话与消息接口。 */
@Tag(name = "对话-会话")
@RestController
@RequestMapping("/api/v1/chat")
public class ChatConversationController {

    private final ChatConversationService conversationService;
    private final ChatTranslationService translationService;

    public ChatConversationController(ChatConversationService conversationService,
                                      ChatTranslationService translationService) {
        this.conversationService = conversationService;
        this.translationService = translationService;
    }

    /**
     * 创建会话。
     *
     * @param request 创建请求
     * @return 会话
     */
    @Operation(summary = "创建会话")
    @PostMapping("/conversations")
    public Result<ConversationView> create(@Valid @RequestBody CreateConversationRequest request) {
        long tenantId = TenantContext.getTenantId();
        return Result.ok(conversationService.create(tenantId, CurrentUser.requireUserId(), request));
    }

    /**
     * 创建真人-真人会话。
     *
     * @param request 请求
     * @return 会话
     */
    @Operation(summary = "创建真人会话")
    @PostMapping("/conversations/human")
    public Result<ConversationView> createHuman(@Valid @RequestBody HumanConversationRequest request) {
        long tenantId = TenantContext.getTenantId();
        return Result.ok(conversationService.createHuman(tenantId, CurrentUser.requireUserId(),
                request.peerUserId()));
    }

    /**
     * 发送真人消息。
     *
     * @param id      会话 ID
     * @param request 请求
     * @return 消息
     */
    @Operation(summary = "发送真人消息")
    @PostMapping("/conversations/{id}/messages")
    public Result<MessageView> sendHuman(@PathVariable long id,
                                         @Valid @RequestBody HumanMessageRequest request) {
        long tenantId = TenantContext.getTenantId();
        return Result.ok(conversationService.sendHumanMessage(tenantId,
                CurrentUser.requireUserId(), id, request.content(), request.clientMsgId()));
    }

    /** 更新会话自动翻译/播报开关。 */
    @Operation(summary = "更新会话语言开关")
    @PutMapping("/conversations/{id}/language-settings")
    public Result<ConversationView> languageSettings(@PathVariable long id,
                                                     @RequestBody ConversationLanguageSettingsRequest request) {
        return Result.ok(conversationService.updateLanguageSettings(
                TenantContext.getTenantId(), CurrentUser.requireUserId(), id,
                !Boolean.FALSE.equals(request.autoTranslate()),
                Boolean.TRUE.equals(request.autoSpeak())));
    }

    /** 手动触发消息翻译。 */
    @Operation(summary = "手动翻译消息")
    @PostMapping("/conversations/{id}/messages/{messageId}/translation")
    public Result<Void> translate(@PathVariable long id, @PathVariable long messageId) {
        long tenantId = TenantContext.getTenantId();
        conversationService.get(tenantId, CurrentUser.requireUserId(), id);
        translationService.schedule(tenantId, id, messageId, true);
        return Result.ok();
    }

    /**
     * 标记已读。
     *
     * @param id      会话 ID
     * @param request 请求
     * @return 空
     */
    @Operation(summary = "标记会话已读")
    @PostMapping("/conversations/{id}/read")
    public Result<Void> read(@PathVariable long id, @Valid @RequestBody ReadRequest request) {
        long tenantId = TenantContext.getTenantId();
        conversationService.markRead(tenantId, CurrentUser.requireUserId(), id, request.lastSeq());
        return Result.ok();
    }

    /**
     * 标记语音消息已播放。
     *
     * @param id      会话 ID
     * @param request 最后播放序号
     * @return 空
     */
    @Operation(summary = "标记语音已播放")
    @PostMapping("/conversations/{id}/voice-played")
    public Result<Void> voicePlayed(@PathVariable long id,
                                    @Valid @RequestBody ReadRequest request) {
        long tenantId = TenantContext.getTenantId();
        conversationService.markVoicePlayed(tenantId, CurrentUser.requireUserId(), id,
                request.lastSeq());
        return Result.ok();
    }

    /**
     * 分页查询会话。
     *
     * @param page 页码
     * @param size 条数
     * @return 分页
     */
    @Operation(summary = "分页查询会话")
    @GetMapping("/conversations")
    public Result<PageResult<ConversationView>> list(@RequestParam(defaultValue = "1") long page,
                                                     @RequestParam(defaultValue = "20") long size) {
        long tenantId = TenantContext.getTenantId();
        return Result.ok(conversationService.list(tenantId, CurrentUser.requireUserId(), page, size));
    }

    /**
     * 会话详情。
     *
     * @param id 会话 ID
     * @return 会话
     */
    @Operation(summary = "会话详情")
    @GetMapping("/conversations/{id}")
    public Result<ConversationView> get(@PathVariable long id) {
        long tenantId = TenantContext.getTenantId();
        return Result.ok(conversationService.get(tenantId, CurrentUser.requireUserId(), id));
    }

    /**
     * 会话消息。
     *
     * @param id        会话 ID
     * @param beforeSeq 起始序号（不含）
     * @param size      条数
     * @return 消息
     */
    @Operation(summary = "加载会话消息")
    @GetMapping("/conversations/{id}/messages")
    public Result<List<MessageView>> messages(@PathVariable long id,
                                              @RequestParam(required = false) Long beforeSeq,
                                              @RequestParam(defaultValue = "30") int size) {
        long tenantId = TenantContext.getTenantId();
        return Result.ok(conversationService.messages(
                tenantId, CurrentUser.requireUserId(), id, beforeSeq, size));
    }

    /**
     * 删除会话。
     *
     * @param id 会话 ID
     * @return 空
     */
    @Operation(summary = "删除会话")
    @DeleteMapping("/conversations/{id}")
    public Result<Void> delete(@PathVariable long id) {
        long tenantId = TenantContext.getTenantId();
        conversationService.delete(tenantId, CurrentUser.requireUserId(), id);
        return Result.ok();
    }

    /**
     * 查询最近删除的机器人会话。
     *
     * @return 最近删除
     */
    @Operation(summary = "最近删除会话")
    @GetMapping("/conversations/deleted")
    public Result<List<DeletedConversationView>> deleted() {
        return Result.ok(conversationService.deleted(
                TenantContext.getTenantId(), CurrentUser.requireUserId()));
    }

    /**
     * 清理空机器人会话。
     *
     * @return 清理结果
     */
    @Operation(summary = "清理空会话")
    @DeleteMapping("/conversations/empty")
    public Result<EmptyCleanupView> deleteEmpty() {
        return Result.ok(conversationService.deleteEmpty(
                TenantContext.getTenantId(), CurrentUser.requireUserId()));
    }

    /**
     * 恢复逻辑删除的机器人会话。
     *
     * @param id 会话 ID
     * @return 会话
     */
    @Operation(summary = "恢复会话")
    @PostMapping("/conversations/{id}/restore")
    public Result<ConversationView> restore(@PathVariable long id) {
        return Result.ok(conversationService.restore(
                TenantContext.getTenantId(), CurrentUser.requireUserId(), id));
    }
}
