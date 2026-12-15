/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.assistant.adapter.web;

import com.maas.assistant.app.service.KbService;
import com.maas.assistant.domain.repository.KbRepository;
import com.maas.common.core.result.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 知识库内部检索接口（供聊天 Prompt 组装）。
 *
 * <p>分层：adapter/web。</p>
 */
@Tag(name = "内部-知识库")
@RestController
@RequestMapping("/internal/assistant/kb")
public class InternalKbController {

    private final KbService kbService;

    public InternalKbController(KbService kbService) {
        this.kbService = kbService;
    }

    /** Top-N 检索。 */
    @Operation(summary = "知识库检索")
    @GetMapping("/search")
    public Result<List<KbRepository.Hit>> search(@RequestParam(defaultValue = "zh-CN") String locale,
                                                 @RequestParam(required = false) String module,
                                                 @RequestParam(required = false) String q,
                                                 @RequestParam(defaultValue = "5") int limit) {
        return Result.ok(kbService.search(locale, module, q, limit));
    }
}
