/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.adapter.web;

import com.maas.chat.adapter.web.dto.ChatPreferenceRequest;
import com.maas.chat.adapter.web.dto.ChatPreferenceView;
import com.maas.chat.app.service.ChatPreferenceService;
import com.maas.chat.app.support.CurrentUser;
import com.maas.common.core.result.Result;
import com.maas.common.core.tenant.TenantContext;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 元境账号级语音偏好入口。 */
@Tag(name = "对话-语音偏好")
@RestController
@RequestMapping("/api/v1/chat")
public class ChatPreferenceController {

    private final ChatPreferenceService service;

    public ChatPreferenceController(ChatPreferenceService service) {
        this.service = service;
    }

    /** 获取当前用户偏好。 */
    @Operation(summary = "获取语音偏好")
    @GetMapping("/preferences")
    public Result<ChatPreferenceView> get() {
        return Result.ok(service.get(TenantContext.getTenantId(), CurrentUser.requireUserId()));
    }

    /** 更新当前用户偏好。 */
    @Operation(summary = "更新语音偏好")
    @PutMapping("/preferences")
    public Result<ChatPreferenceView> update(@Valid @RequestBody ChatPreferenceRequest request) {
        return Result.ok(service.update(TenantContext.getTenantId(),
                CurrentUser.requireUserId(), request));
    }
}
