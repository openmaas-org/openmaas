/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.adapter.web;

import com.maas.chat.adapter.web.dto.DelegationStartRequest;
import com.maas.chat.adapter.web.dto.DelegationView;
import com.maas.chat.app.service.ChatDelegationService;
import com.maas.chat.app.support.CurrentUser;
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
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 真人会话 AI 托管授权入口。 */
@Tag(name = "对话-AI 托管")
@RestController
@RequestMapping("/api/v1/chat")
public class ChatDelegationController {

    private final ChatDelegationService service;

    public ChatDelegationController(ChatDelegationService service) {
        this.service = service;
    }

    /** 查询当前会话托管状态。 */
    @Operation(summary = "查询 AI 托管")
    @GetMapping("/conversations/{id}/delegation")
    public Result<DelegationView> get(@PathVariable long id) {
        return Result.ok(service.view(TenantContext.getTenantId(),
                CurrentUser.requireUserId(), id));
    }

    /** 查询会话托管历史。 */
    @Operation(summary = "查询 AI 托管历史")
    @GetMapping("/conversations/{id}/delegations")
    public Result<List<DelegationView>> history(@PathVariable long id) {
        return Result.ok(service.history(TenantContext.getTenantId(),
                CurrentUser.requireUserId(), id));
    }

    /** 开启 AI 托管。 */
    @Operation(summary = "开启 AI 托管")
    @PostMapping("/conversations/{id}/delegation")
    public Result<DelegationView> start(@PathVariable long id,
                                        @Valid @RequestBody DelegationStartRequest request) {
        return Result.ok(service.start(TenantContext.getTenantId(),
                CurrentUser.requireUserId(), id, request));
    }

    /** 结束当前用户托管。 */
    @Operation(summary = "结束 AI 托管")
    @DeleteMapping("/conversations/{id}/delegation")
    public Result<Void> stop(@PathVariable long id) {
        service.stop(TenantContext.getTenantId(), CurrentUser.requireUserId(), id);
        return Result.ok();
    }
}
