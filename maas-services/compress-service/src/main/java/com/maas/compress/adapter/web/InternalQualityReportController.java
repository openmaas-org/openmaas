/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.adapter.web;

import com.maas.common.core.result.Result;
import com.maas.compress.adapter.web.dto.QualityReportImportRequest;
import com.maas.compress.adapter.web.dto.QualityReportResponse;
import com.maas.compress.app.service.QualityReportService;
import com.maas.compress.app.support.InternalTokenVerifier;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 质量报告内部导入接口：供长期 daemon 使用，不依赖用户 JWT。
 *
 * <p>分层：adapter/web。仅允许携带 X-Internal-Token 的内部调用。</p>
 */
@Tag(name = "压缩质量内部接口", description = "质量报告 daemon 导入")
@RestController
@RequestMapping("/internal/compress-quality")
public class InternalQualityReportController {

    private final QualityReportService service;
    private final InternalTokenVerifier tokenVerifier;

    public InternalQualityReportController(QualityReportService service,
                                           InternalTokenVerifier tokenVerifier) {
        this.service = service;
        this.tokenVerifier = tokenVerifier;
    }

    /** 导入质量报告。 */
    @Operation(summary = "内部导入质量报告")
    @PostMapping("/import")
    public Result<QualityReportResponse> importReport(
            @RequestHeader(value = "X-Internal-Token", required = false) String token,
            @Valid @RequestBody QualityReportImportRequest request) {
        tokenVerifier.verify(token);
        return Result.ok(service.importReport(request));
    }
}
