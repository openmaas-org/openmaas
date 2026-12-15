/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.adapter.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.maas.admin.domain.vo.RoleCodes;
import com.maas.admin.infrastructure.rpc.AssistantAdminClient;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.result.Result;
import com.maas.common.web.security.RequireRole;
import com.maas.common.web.security.UserContext;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 助手模型配置代理（管理端 ↔ assistant-service）。
 *
 * <p>分层：adapter/web。平台管理员可指定 tenantId；租户管理员仅自己的租户。</p>
 */
@Tag(name = "管理-助手模型配置")
@RestController
@RequestMapping("/api/v1/admin/assistant/model-config")
@RequireRole({RoleCodes.PLATFORM_ADMIN, RoleCodes.TENANT_ADMIN})
public class AdminAssistantController {

    private final AssistantAdminClient client;

    public AdminAssistantController(AssistantAdminClient client) {
        this.client = client;
    }

    /** 查询生效配置。 */
    @Operation(summary = "查询助手模型配置")
    @GetMapping
    public Result<JsonNode> get(@RequestParam(required = false) Long tenantId) {
        return Result.ok(unwrap(client.modelConfig(scopeTenant(tenantId))));
    }

    /** 保存配置。 */
    @Operation(summary = "保存助手模型配置")
    @PutMapping
    public Result<JsonNode> update(@RequestParam(required = false) Long tenantId,
                                   @RequestBody JsonNode body) {
        return Result.ok(unwrap(client.updateModelConfig(scopeTenant(tenantId), body)));
    }

    /** 连通性测试。 */
    @Operation(summary = "助手模型连通性测试")
    @PostMapping("/test")
    public Result<JsonNode> test(@RequestParam(required = false) Long tenantId) {
        return Result.ok(unwrap(client.test(scopeTenant(tenantId))));
    }

    /** 平台管理员可指定租户；否则限本租户。 */
    private long scopeTenant(Long tenantId) {
        if (UserContext.isPlatformAdmin()) {
            return tenantId == null ? 0L : tenantId;
        }
        Long own = UserContext.get() == null ? null : UserContext.get().getTenantId();
        return own == null ? 0L : own;
    }

    /** 解包下游 Result，失败抛出业务异常。 */
    private JsonNode unwrap(JsonNode node) {
        if (node == null) {
            throw new BizException(ErrorCode.INTERNAL_ERROR, "上游服务无响应");
        }
        if (node.path("code").asInt(-1) != 0) {
            throw new BizException(ErrorCode.INVALID_PARAM,
                    node.path("message").asText("上游调用失败"));
        }
        return node.path("data");
    }
}
