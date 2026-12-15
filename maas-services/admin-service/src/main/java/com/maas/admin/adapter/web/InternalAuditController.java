/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.adapter.web;

import com.maas.admin.app.service.AuditService;
import com.maas.common.core.result.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 内部审计写入接口。
 *
 * <p>分层：adapter/web。仅集群内访问；调用方必须传入已鉴权的用户信息。</p>
 */
@Tag(name = "内部-审计")
@RestController
@RequestMapping("/internal/admin/audit")
public class InternalAuditController {

    private final AuditService auditService;

    public InternalAuditController(AuditService auditService) {
        this.auditService = auditService;
    }

    /**
     * 写入一条内部审计。
     *
     * @param request 审计请求
     * @return 空结果
     */
    @Operation(summary = "写入内部审计")
    @PostMapping
    public Result<Void> record(@RequestBody InternalAuditRequest request) {
        auditService.recordUser(request.tenantId(), request.userId(), request.username(),
                request.action(), request.resource(), request.resourceId(), request.detailJson());
        return Result.ok(null);
    }

    /** 内部审计请求。 */
    public record InternalAuditRequest(Long tenantId, String userId, String username,
                                       String action, String resource, String resourceId,
                                       String detailJson) {
    }
}
