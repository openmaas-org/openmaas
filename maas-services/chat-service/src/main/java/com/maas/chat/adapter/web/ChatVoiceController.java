/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.adapter.web;

import com.maas.chat.adapter.web.dto.VoiceTurnResponse;
import com.maas.chat.app.service.ChatVoiceService;
import com.maas.chat.app.support.CurrentUser;
import com.maas.common.core.result.Result;
import com.maas.common.core.tenant.TenantContext;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** 语音消息入口。 */
@Tag(name = "对话-语音")
@RestController
@RequestMapping("/api/v1/chat")
public class ChatVoiceController {

    private final ChatVoiceService voiceService;

    public ChatVoiceController(ChatVoiceService voiceService) {
        this.voiceService = voiceService;
    }

    /**
     * 上传语音并转写后提交 turn。
     *
     * @param id          会话 ID
     * @param file        音频
     * @param voiceReply  是否语音回复
     * @param clientMsgId 客户端幂等 ID
     * @param language    语音识别语言
     * @return 202
     */
    @Operation(summary = "提交语音消息")
    @PostMapping(value = "/conversations/{id}/voice-turns",
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.ACCEPTED)
    public Result<VoiceTurnResponse> submit(@PathVariable long id,
                                            @RequestPart("file") MultipartFile file,
                                            @RequestParam(defaultValue = "true") boolean voiceReply,
                                            @RequestParam(required = false) String clientMsgId,
                                            @RequestParam(defaultValue = "zh-CN") String language) {
        long tenantId = TenantContext.getTenantId();
        return Result.ok(voiceService.submit(tenantId, CurrentUser.requireUserId(), id,
                file, voiceReply, clientMsgId, language));
    }
}
