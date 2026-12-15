/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.adapter.web;

import com.maas.common.core.result.Result;
import com.maas.pipeline.app.service.PipelineTriggerService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 流水线 Webhook 触发接口。
 *
 * <p>分层：adapter/web。使用不可猜测令牌，不依赖登录态。</p>
 */
@Tag(name = "AI 训推流水线-Webhook", description = "令牌触发运行")
@RestController
@RequestMapping("/api/v1/pipeline/triggers/webhook")
public class PipelineTriggerWebhookController {

    private final PipelineTriggerService service;

    public PipelineTriggerWebhookController(PipelineTriggerService service) {
        this.service = service;
    }

    /** 令牌触发。 */
    @Operation(summary = "Webhook 触发流水线")
    @PostMapping("/{token}")
    public Result<Map<String, Object>> invoke(@PathVariable String token) {
        return Result.ok(service.invokeByToken(token));
    }
}
