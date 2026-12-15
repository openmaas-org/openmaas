/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.adapter.web;

import com.maas.chat.adapter.web.dto.ChatCapabilitiesView;
import com.maas.chat.app.service.ChatCapabilitiesService;
import com.maas.common.core.result.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 对话应用能力接口。
 *
 * <p>分层：adapter/web。用于前端判断语音/图片入口是否展示。</p>
 */
@Tag(name = "对话-能力")
@RestController
@RequestMapping("/api/v1/chat")
public class ChatCapabilitiesController {

    private final ChatCapabilitiesService capabilitiesService;

    public ChatCapabilitiesController(ChatCapabilitiesService capabilitiesService) {
        this.capabilitiesService = capabilitiesService;
    }

    /**
     * 获取能力快照。
     *
     * @return 能力快照
     */
    @Operation(summary = "对话应用能力快照")
    @GetMapping("/capabilities")
    public Result<ChatCapabilitiesView> capabilities() {
        return Result.ok(capabilitiesService.snapshot());
    }
}
