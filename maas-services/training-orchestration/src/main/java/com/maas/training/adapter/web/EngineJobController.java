/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.adapter.web;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.result.Result;
import com.maas.training.app.service.EngineJobService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/** 引擎作业详情（只读，公开）。分层：adapter/web。 */
@Tag(name = "引擎作业")
@RestController
@RequestMapping("/api/v1/engine-jobs")
public class EngineJobController {

    private final EngineJobService engineJobService;

    public EngineJobController(EngineJobService engineJobService) {
        this.engineJobService = engineJobService;
    }

    @Operation(summary = "引擎作业详情")
    @GetMapping("/{engineJobId}")
    public Result<Map<String, Object>> detail(@PathVariable String engineJobId) {
        var po = engineJobService.find(engineJobId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "引擎作业不存在"));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("engineJobId", po.getEngineJobId());
        out.put("trainingJobId", po.getTrainingJobId());
        out.put("nodeId", po.getNodeId());
        out.put("image", po.getImage());
        out.put("containerId", po.getContainerId());
        out.put("status", po.getStatus());
        out.put("exitCode", po.getExitCode());
        out.put("createdAt", po.getCreatedAt());
        out.put("startedAt", po.getStartedAt());
        out.put("finishedAt", po.getFinishedAt());
        return Result.ok(out);
    }
}
