/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.adapter.web;

import com.maas.chat.adapter.web.dto.MessageView;
import com.maas.chat.app.service.ChatHumanMediaService;
import com.maas.chat.app.support.CurrentUser;
import com.maas.common.core.result.Result;
import com.maas.common.core.tenant.TenantContext;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** 真人图片/语音消息入口。 */
@Tag(name = "对话-真人媒体")
@RestController
@RequestMapping("/api/v1/chat")
public class ChatHumanMediaController {

    private final ChatHumanMediaService mediaService;

    public ChatHumanMediaController(ChatHumanMediaService mediaService) {
        this.mediaService = mediaService;
    }

    /**
     * 发送本地图片。
     *
     * @param id      会话 ID
     * @param file    图片
     * @param caption 文案
     * @return 消息
     */
    @Operation(summary = "发送真人图片")
    @PostMapping(value = "/conversations/{id}/image-messages",
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Result<MessageView> send(@PathVariable long id,
                                    @RequestPart("file") MultipartFile file,
                                    @RequestParam(required = false) String caption) {
        long tenantId = TenantContext.getTenantId();
        return Result.ok(mediaService.sendImage(tenantId, CurrentUser.requireUserId(), id,
                file, caption));
    }

    /**
     * 发送本地语音（自动 ASR 转写）。
     *
     * @param id   会话 ID
     * @param file 音频
     * @return 消息
     */
    @Operation(summary = "发送真人语音")
    @PostMapping(value = "/conversations/{id}/voice-messages",
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Result<MessageView> sendVoice(@PathVariable long id,
                                         @RequestPart("file") MultipartFile file,
                                         @RequestParam(defaultValue = "zh-CN") String language) {
        long tenantId = TenantContext.getTenantId();
        return Result.ok(mediaService.sendVoice(tenantId, CurrentUser.requireUserId(), id, file,
                language));
    }
}
