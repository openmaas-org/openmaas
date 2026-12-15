/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.scheduler.adapter.web;

import com.maas.common.core.result.Result;
import com.maas.common.web.security.RequirePermission;
import com.maas.scheduler.adapter.web.dto.GpuKillRequest;
import com.maas.scheduler.app.service.GpuKillService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * GPU 进程终止接口（高风险，需 gpu:kill 权限；仅允许该卡运行分配内 PID）。
 */
@Tag(name = "GPU 进程", description = "GPU 进程终止（严格门控 + 审计）")
@RestController
@RequestMapping("/api/v1")
public class GpuKillController {

    private final GpuKillService killService;

    public GpuKillController(GpuKillService killService) {
        this.killService = killService;
    }

    /** 终止指定 GPU 上的进程。 */
    @Operation(summary = "终止 GPU 进程")
    @RequirePermission(module = "gpu", action = "kill")
    @PostMapping("/gpu/kill-process")
    public Result<Boolean> kill(@RequestBody GpuKillRequest req) {
        if (req.nodeId() == null || req.deviceIndex() == null) {
            return Result.ok(false);
        }
        return Result.ok(killService.kill(req.nodeId(), req.deviceIndex(), req.pids(), req.signal()));
    }
}
