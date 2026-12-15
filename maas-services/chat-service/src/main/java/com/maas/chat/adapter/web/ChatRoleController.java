/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.adapter.web;

import com.maas.chat.adapter.web.dto.RoleView;
import com.maas.chat.app.service.ChatConversationService;
import com.maas.common.core.result.Result;
import com.maas.common.core.tenant.TenantContext;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 内置角色卡接口。 */
@Tag(name = "对话-角色")
@RestController
@RequestMapping("/api/v1/chat")
public class ChatRoleController {

    private final ChatConversationService conversationService;

    public ChatRoleController(ChatConversationService conversationService) {
        this.conversationService = conversationService;
    }

    /**
     * 列出当前租户内置角色。
     *
     * @return 角色列表
     */
    @Operation(summary = "内置角色卡")
    @GetMapping("/roles")
    public Result<List<RoleView>> roles() {
        return Result.ok(conversationService.roles(TenantContext.getTenantId()));
    }
}
