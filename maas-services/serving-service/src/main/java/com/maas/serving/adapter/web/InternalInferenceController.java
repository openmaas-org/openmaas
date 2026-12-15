/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.adapter.web;

import com.maas.common.core.result.Result;
import com.maas.serving.app.service.InferenceCommandService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 推理内部接口（集群内，供 scheduler 手动释放转发）。
 *
 * <p>分层：adapter/web。不对外暴露（网关不路由 /internal/**）。</p>
 */
@Tag(name = "推理内部接口", description = "供 scheduler 释放显存（M2）")
@RestController
@RequestMapping("/internal/inference-endpoints")
public class InternalInferenceController {

    private final InferenceCommandService commandService;

    public InternalInferenceController(InferenceCommandService commandService) {
        this.commandService = commandService;
    }

    /**
     * 释放端点显存（停止运行时，保留端点记录）。
     *
     * @param id 端点 ID
     * @return 空结果
     */
    @Operation(summary = "释放端点显存（内部）")
    @PostMapping("/{id}/release")
    public Result<Void> release(@PathVariable Long id) {
        commandService.release(id);
        return Result.ok();
    }
}
