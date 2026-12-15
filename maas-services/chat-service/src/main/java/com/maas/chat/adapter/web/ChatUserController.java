/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.adapter.web;

import com.maas.chat.adapter.web.dto.ChatUserView;
import com.maas.chat.app.service.ChatUserDirectoryClient;
import com.maas.chat.app.support.CurrentUser;
import com.maas.common.core.result.Result;
import com.maas.common.core.tenant.TenantContext;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 同租户可聊天用户搜索。 */
@Tag(name = "对话-用户")
@RestController
@RequestMapping("/api/v1/chat")
public class ChatUserController {

    private final ChatUserDirectoryClient directory;

    public ChatUserController(ChatUserDirectoryClient directory) {
        this.directory = directory;
    }

    /**
     * 前缀搜索用户（排除自己）。
     *
     * @param q 关键词
     * @return 用户
     */
    @Operation(summary = "搜索同租户用户")
    @GetMapping("/users/search")
    public Result<List<ChatUserView>> search(@RequestParam(defaultValue = "") String q) {
        long self = CurrentUser.requireUserId();
        List<ChatUserView> rows = directory.search(TenantContext.getTenantId(), q).stream()
                .filter(user -> !Long.valueOf(self).equals(user.id()))
                .toList();
        return Result.ok(rows);
    }
}
