/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.adapter.web;

import com.maas.chat.adapter.web.dto.TurnRequest;
import com.maas.chat.adapter.web.dto.TurnResponse;
import com.maas.chat.app.service.ChatTurnService;
import com.maas.chat.app.support.CurrentUser;
import com.maas.common.core.result.Result;
import com.maas.common.core.tenant.TenantContext;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** 提交对话 turn。 */
@Tag(name = "对话-轮次")
@RestController
@RequestMapping("/api/v1/chat")
public class ChatTurnController {

    private final ChatTurnService turnService;

    public ChatTurnController(ChatTurnService turnService) {
        this.turnService = turnService;
    }

    /** 重试失败的 assistant 回复。 */
    @Operation(summary = "重试失败的回复")
    @PostMapping("/conversations/{id}/messages/{messageId}/retry")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public Result<TurnResponse> retry(@PathVariable long id, @PathVariable long messageId) {
        return Result.ok(turnService.retry(TenantContext.getTenantId(),
                CurrentUser.requireUserId(), id, messageId));
    }

    /**
     * 提交一轮文本对话，返回 202。
     *
     * @param id      会话 ID
     * @param request 请求
     * @return turn 信息
     */
    @Operation(summary = "提交文本对话")
    @PostMapping("/conversations/{id}/turns")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public Result<TurnResponse> submit(@PathVariable long id,
                                       @Valid @RequestBody TurnRequest request) {
        long tenantId = TenantContext.getTenantId();
        return Result.ok(turnService.submit(tenantId, CurrentUser.requireUserId(), id, request));
    }
}
