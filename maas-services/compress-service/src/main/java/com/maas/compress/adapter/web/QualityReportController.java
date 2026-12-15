/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.adapter.web;

import com.maas.common.core.result.Result;
import com.maas.common.web.security.RequireRole;
import com.maas.common.web.security.UserContext;
import com.maas.compress.adapter.web.dto.QualityOverviewResponse;
import com.maas.compress.adapter.web.dto.QualityReportImportRequest;
import com.maas.compress.adapter.web.dto.QualityReportResponse;
import com.maas.compress.app.service.QualityReportService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 压缩质量中心接口：只读快照与受控导入。
 *
 * <p>分层：adapter/web。</p>
 */
@Tag(name = "压缩质量", description = "G0/金标/Judge 质量快照")
@RestController
@RequestMapping("/api/v1/compress-quality")
public class QualityReportController {

    private final QualityReportService service;

    public QualityReportController(QualityReportService service) {
        this.service = service;
    }

    /** 总览。 */
    @Operation(summary = "压缩质量总览")
    @GetMapping("/overview")
    public Result<QualityOverviewResponse> overview(
            @RequestParam(required = false) String profile) {
        return Result.ok(service.overview(profile));
    }

    /** 报告列表。 */
    @Operation(summary = "质量报告列表")
    @GetMapping("/reports")
    public Result<List<QualityReportResponse>> reports(
            @RequestParam(required = false) String scopeType,
            @RequestParam(required = false) Long scopeId,
            @RequestParam(required = false) String reportType,
            @RequestParam(required = false) String profile,
            @RequestParam(required = false) Integer limit) {
        return Result.ok(service.list(scopeType, scopeId, reportType, profile, limit));
    }

    /** 报告详情。 */
    @Operation(summary = "质量报告详情")
    @GetMapping("/reports/{id}")
    public Result<QualityReportResponse> detail(@PathVariable Long id) {
        return Result.ok(service.get(id));
    }

    /** 导入报告（仅管理员）。 */
    @Operation(summary = "导入质量报告")
    @RequireRole({UserContext.ROLE_PLATFORM_ADMIN, "TENANT_ADMIN"})
    @PostMapping("/import")
    public Result<QualityReportResponse> importReport(
            @Valid @RequestBody QualityReportImportRequest request) {
        return Result.ok(service.importReport(request));
    }
}
