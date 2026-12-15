/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.assistant.adapter.web;

import com.maas.assistant.app.port.LlmClient;
import com.maas.assistant.app.port.LlmMessage;
import com.maas.assistant.app.port.LlmOptions;
import com.maas.assistant.app.port.LlmResult;
import com.maas.assistant.app.service.ModelConfigService;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.result.Result;
import com.maas.common.core.tenant.TenantContext;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 智伴内部接口（供管理面调用）。
 *
 * <p>分层：adapter/web。仅集群内访问，按 {@code tenantId} 解析该租户生效配置。</p>
 */
@Tag(name = "内部-助手")
@RestController
@RequestMapping("/internal/assistant")
public class InternalAssistantController {

    private final ModelConfigService modelConfigService;
    private final LlmClient llmClient;

    public InternalAssistantController(ModelConfigService modelConfigService, LlmClient llmClient) {
        this.modelConfigService = modelConfigService;
        this.llmClient = llmClient;
    }

    /**
     * 连通性测试：用租户生效配置发一条极短提示。
     *
     * @param tenantId 租户 ID
     * @return {ok, model, latencyMs} 或 {ok:false, message}
     */
    @Operation(summary = "助手模型连通性测试")
    @PostMapping("/model-config/test")
    public Result<Map<String, Object>> test(@RequestParam(defaultValue = "0") long tenantId) {
        TenantContext.set(tenantId);
        try {
            LlmOptions options = modelConfigService.resolveOptions(null);
            if (options == null || options.apiKey() == null || options.apiKey().isBlank()) {
                return Result.fail(ErrorCode.INVALID_PARAM, "未配置模型或 API Key");
            }
            LlmResult result = llmClient.stream(List.of(new LlmMessage("user", "ping")),
                    options, delta -> {
                    });
            Map<String, Object> data = new HashMap<>();
            data.put("ok", true);
            data.put("model", options.model());
            data.put("latencyMs", result.latencyMs());
            return Result.ok(data);
        } catch (Exception ex) {
            Map<String, Object> data = new HashMap<>();
            data.put("ok", false);
            data.put("message", ex.getMessage() == null ? "调用失败" : ex.getMessage());
            return Result.ok(data);
        } finally {
            TenantContext.clear();
        }
    }
}
