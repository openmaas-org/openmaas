/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.assistant.adapter.web;

import com.maas.assistant.adapter.web.dto.SpecAssistRequest;
import com.maas.assistant.app.service.SpecAssistService;
import com.maas.common.core.result.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 镜像规约智伴接口。分层：adapter/web。 */
@Tag(name = "智伴-镜像规约")
@RestController
@RequestMapping("/api/v1/assistant")
public class AssistantSpecAssistController {

    private final SpecAssistService service;

    public AssistantSpecAssistController(SpecAssistService service) {
        this.service = service;
    }

    @Operation(summary = "规约智伴：生成/修复/解释")
    @PostMapping("/spec-assist")
    public Result<SpecAssistService.Result> assist(@RequestBody SpecAssistRequest request) {
        return Result.ok(service.assist(request.action(), request.requirement(),
                request.spec(), request.errors(), request.locale()));
    }
}
