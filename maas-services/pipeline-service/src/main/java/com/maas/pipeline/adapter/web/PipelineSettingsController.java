/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.adapter.web;

import com.maas.common.core.result.Result;
import com.maas.common.web.security.RequirePermission;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 流水线可选能力开关接口。
 *
 * <p>分层：adapter/web。审批默认关闭，避免开源部署被额外流程阻断。</p>
 */
@RestController
@RequestMapping("/api/v1/pipeline/settings")
@RequirePermission(module = "pipeline", action = "read")
public class PipelineSettingsController {

    private final boolean approvalEnabled;

    public PipelineSettingsController(
            @Value("${maas.pipeline.approval.enabled:false}") boolean approvalEnabled) {
        this.approvalEnabled = approvalEnabled;
    }

    /** 查询可选能力开关。 */
    @GetMapping
    public Result<Map<String, Boolean>> get() {
        return Result.ok(Map.of("approvalEnabled", approvalEnabled));
    }
}
