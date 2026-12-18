/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.adapter.web;

import com.maas.common.core.result.Result;
import com.maas.common.web.PublicUrlResolver;
import com.maas.common.web.security.RequirePermission;
import com.maas.pipeline.adapter.web.dto.PipelineTriggerRequest;
import com.maas.pipeline.adapter.web.dto.PipelineTriggerResponse;
import com.maas.pipeline.app.service.PipelineTriggerService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 流水线触发器接口。
 *
 * <p>分层：adapter/web。</p>
 */
@Tag(name = "AI 训推流水线-触发器", description = "Cron/Webhook 触发运行")
@RestController
@RequestMapping("/api/v1/pipeline/triggers")
@RequirePermission(module = "pipeline", action = "read")
public class PipelineTriggerController {

    private static final String WEBHOOK_PATH = "/api/v1/pipeline/triggers/webhook/";

    private final PipelineTriggerService service;
    private final String publicBaseUrl;
    private final int publicPort;

    public PipelineTriggerController(PipelineTriggerService service,
                                     @Value("${maas.public.base-url:}") String publicBaseUrl,
                                     @Value("${maas.public.port:${MAAS_PUBLIC_PORT:18080}}") int publicPort) {
        this.service = service;
        this.publicBaseUrl = publicBaseUrl;
        this.publicPort = publicPort;
    }

    /** 列表。 */
    @Operation(summary = "查询流水线触发器")
    @GetMapping
    public Result<List<PipelineTriggerResponse>> list(HttpServletRequest request) {
        String base = PublicUrlResolver.baseUrl(request, publicBaseUrl, publicPort) + WEBHOOK_PATH;
        return Result.ok(service.list().stream().map(item -> withWebhookUrl(item, base)).toList());
    }

    /** 创建。 */
    @Operation(summary = "创建流水线触发器")
    @RequirePermission(module = "pipeline", action = "create")
    @PostMapping
    public Result<PipelineTriggerResponse> create(@Valid @RequestBody PipelineTriggerRequest request,
                                                  HttpServletRequest httpRequest) {
        String base = PublicUrlResolver.baseUrl(httpRequest, publicBaseUrl, publicPort) + WEBHOOK_PATH;
        return Result.ok(withWebhookUrl(service.create(request), base));
    }

    /** 附加当前请求实例可用的 Webhook 地址。 */
    private PipelineTriggerResponse withWebhookUrl(PipelineTriggerResponse item, String base) {
        return new PipelineTriggerResponse(item.id(), item.name(), item.triggerType(), item.cronExpr(),
                item.webhookToken(), item.pipelineId(), item.configJson(), item.enabled(),
                item.nextRunAt(), item.lastRunAt(), item.createdAt(), base + item.webhookToken());
    }

    /** 删除。 */
    @Operation(summary = "删除流水线触发器")
    @RequirePermission(module = "pipeline", action = "update")
    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return Result.ok(null);
    }
}
