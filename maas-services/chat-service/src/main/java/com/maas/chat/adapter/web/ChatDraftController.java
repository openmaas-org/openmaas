/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.adapter.web;

import com.maas.chat.adapter.web.dto.DraftCreateRequest;
import com.maas.chat.adapter.web.dto.DraftUpdateRequest;
import com.maas.chat.adapter.web.dto.DraftView;
import com.maas.chat.adapter.web.dto.TurnResponse;
import com.maas.chat.app.service.ChatDraftService;
import com.maas.chat.app.support.CurrentUser;
import com.maas.common.core.result.Result;
import com.maas.common.core.tenant.TenantContext;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** AI 代写草稿接口。 */
@Tag(name = "对话-AI 代写")
@RestController
@RequestMapping("/api/v1/chat")
public class ChatDraftController {

    private final ChatDraftService draftService;

    public ChatDraftController(ChatDraftService draftService) {
        this.draftService = draftService;
    }

    /**
     * 生成草稿。
     *
     * @param id      会话 ID
     * @param request 请求
     * @return 草稿
     */
    @Operation(summary = "生成 AI 代写草稿")
    @PostMapping("/conversations/{id}/drafts")
    public Result<DraftView> create(@PathVariable long id,
                                    @Valid @RequestBody DraftCreateRequest request) {
        long tenantId = TenantContext.getTenantId();
        return Result.ok(draftService.create(tenantId, CurrentUser.requireUserId(), id, request));
    }

    /**
     * 更新草稿。
     *
     * @param id      会话 ID
     * @param draftId 草稿 ID
     * @param request 请求
     * @return 草稿
     */
    @Operation(summary = "更新 AI 代写草稿")
    @PutMapping("/conversations/{id}/drafts/{draftId}")
    public Result<DraftView> update(@PathVariable long id, @PathVariable long draftId,
                                    @Valid @RequestBody DraftUpdateRequest request) {
        long tenantId = TenantContext.getTenantId();
        return Result.ok(draftService.update(tenantId, CurrentUser.requireUserId(), id, draftId,
                request.content()));
    }

    /**
     * 发送草稿。
     *
     * @param id      会话 ID
     * @param draftId 草稿 ID
     * @return 202
     */
    @Operation(summary = "发送 AI 代写草稿")
    @PostMapping("/conversations/{id}/drafts/{draftId}/send")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public Result<TurnResponse> send(@PathVariable long id, @PathVariable long draftId) {
        long tenantId = TenantContext.getTenantId();
        return Result.ok(draftService.send(tenantId, CurrentUser.requireUserId(), id, draftId));
    }

    /**
     * 丢弃草稿。
     *
     * @param id      会话 ID
     * @param draftId 草稿 ID
     * @return 空
     */
    @Operation(summary = "丢弃 AI 代写草稿")
    @PostMapping("/conversations/{id}/drafts/{draftId}/discard")
    public Result<Void> discard(@PathVariable long id, @PathVariable long draftId) {
        long tenantId = TenantContext.getTenantId();
        draftService.discard(tenantId, CurrentUser.requireUserId(), id, draftId);
        return Result.ok();
    }
}
