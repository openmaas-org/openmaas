/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.adapter.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.maas.admin.domain.vo.RoleCodes;
import com.maas.admin.infrastructure.rpc.SchedulerAdminClient;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.result.Result;
import com.maas.common.web.security.RequireRole;
import com.maas.common.web.security.UserContext;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * GPU 策略代理（管理端 ↔ scheduler-service）。
 *
 * <p>分层：adapter/web。</p>
 */
@Tag(name = "管理-GPU策略")
@RestController
@RequestMapping("/api/v1/admin/gpu-policies")
@RequireRole({RoleCodes.PLATFORM_ADMIN, RoleCodes.TENANT_ADMIN})
public class AdminGpuPolicyController {

    private final SchedulerAdminClient client;

    public AdminGpuPolicyController(SchedulerAdminClient client) {
        this.client = client;
    }

    /** 全部策略。 */
    @Operation(summary = "GPU 策略列表")
    @GetMapping
    public Result<JsonNode> list(@RequestParam(required = false) Long tenantId) {
        return Result.ok(unwrap(client.listPolicies(scopeTenant(tenantId))));
    }

    /** 生效策略。 */
    @Operation(summary = "查询生效 GPU 策略")
    @GetMapping("/{scope}")
    public Result<JsonNode> effective(@PathVariable String scope,
                                      @RequestParam(required = false) String scopeKey,
                                      @RequestParam(required = false) Long tenantId) {
        return Result.ok(unwrap(client.effectivePolicy(scopeTenant(tenantId), scope, scopeKey)));
    }

    /** upsert 策略。 */
    @Operation(summary = "保存 GPU 策略")
    @PutMapping("/{scope}")
    public Result<JsonNode> upsert(@PathVariable String scope,
                                   @RequestParam(required = false) Long tenantId,
                                   @RequestBody JsonNode body) {
        return Result.ok(unwrap(client.upsertPolicy(scopeTenant(tenantId), scope, body)));
    }

    private long scopeTenant(Long tenantId) {
        if (UserContext.isPlatformAdmin()) {
            return tenantId == null ? 0L : tenantId;
        }
        Long own = UserContext.get() == null ? null : UserContext.get().getTenantId();
        return own == null ? 0L : own;
    }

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
