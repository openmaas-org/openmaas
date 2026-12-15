/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.adapter.web;

import com.maas.chat.adapter.web.dto.ImageCreateRequest;
import com.maas.chat.adapter.web.dto.ImagePromptRequest;
import com.maas.chat.adapter.web.dto.ImagePromptResponse;
import com.maas.chat.adapter.web.dto.ImageTaskResponse;
import com.maas.chat.app.service.ChatImageService;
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

/** 文生图卡片接口。 */
@Tag(name = "对话-图片")
@RestController
@RequestMapping("/api/v1/chat")
public class ChatImageController {

    private final ChatImageService imageService;

    public ChatImageController(ChatImageService imageService) {
        this.imageService = imageService;
    }

    /**
     * 生成 prompt 建议。
     *
     * @param id      会话 ID
     * @param request 补充要求
     * @return prompt
     */
    @Operation(summary = "建议图像提示词")
    @PostMapping("/conversations/{id}/image-prompt")
    public Result<ImagePromptResponse> suggest(@PathVariable long id,
                                               @Valid @RequestBody ImagePromptRequest request) {
        long tenantId = TenantContext.getTenantId();
        return Result.ok(new ImagePromptResponse(imageService.suggestPrompt(
                tenantId, CurrentUser.requireUserId(), id, request.hint())));
    }

    /**
     * 创建图片卡片。
     *
     * @param id      会话 ID
     * @param request 请求
     * @return 202
     */
    @Operation(summary = "创建文生图卡片")
    @PostMapping("/conversations/{id}/images")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public Result<ImageTaskResponse> create(@PathVariable long id,
                                            @Valid @RequestBody ImageCreateRequest request) {
        long tenantId = TenantContext.getTenantId();
        return Result.ok(imageService.create(
                tenantId, CurrentUser.requireUserId(), id, request));
    }

    /**
     * 取消图片任务。
     *
     * @param id     会话 ID
     * @param taskId 任务 ID
     * @return 空
     */
    @Operation(summary = "取消文生图任务")
    @PostMapping("/conversations/{id}/images/{taskId}/cancel")
    public Result<Void> cancel(@PathVariable long id, @PathVariable long taskId) {
        long tenantId = TenantContext.getTenantId();
        imageService.cancel(tenantId, CurrentUser.requireUserId(), id, taskId);
        return Result.ok();
    }
}
