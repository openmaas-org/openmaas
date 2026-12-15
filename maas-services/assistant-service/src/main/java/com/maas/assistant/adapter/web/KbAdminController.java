/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.assistant.adapter.web;

import com.maas.assistant.adapter.web.dto.KbEntryRequest;
import com.maas.assistant.adapter.web.dto.KbEntryResponse;
import com.maas.assistant.app.service.KbService;
import com.maas.assistant.domain.repository.KbRepository;
import com.maas.common.core.result.Result;
import com.maas.common.web.security.RequireRole;
import com.maas.common.web.security.UserContext;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 知识库维护接口（平台管理员）。
 *
 * <p>分层：adapter/web。</p>
 */
@Tag(name = "管理-知识库")
@RestController
@RequestMapping("/api/v1/assistant/kb")
@RequireRole({UserContext.ROLE_PLATFORM_ADMIN})
public class KbAdminController {

    private final KbService kbService;

    public KbAdminController(KbService kbService) {
        this.kbService = kbService;
    }

    /** 列出条目。 */
    @Operation(summary = "知识库列表")
    @GetMapping
    public Result<List<KbEntryResponse>> list(@RequestParam(defaultValue = "zh-CN") String locale,
                                              @RequestParam(required = false) String module,
                                              @RequestParam(defaultValue = "1") long page,
                                              @RequestParam(defaultValue = "50") long size) {
        return Result.ok(kbService.list(locale, module, page, size).stream()
                .map(this::toResponse).toList());
    }

    /** 条目详情。 */
    @Operation(summary = "知识库详情")
    @GetMapping("/{id}")
    public Result<KbEntryResponse> detail(@PathVariable long id,
                                          @RequestParam(defaultValue = "zh-CN") String locale) {
        return Result.ok(toResponse(kbService.detail(id, locale)));
    }

    /** 新建条目。 */
    @Operation(summary = "新建知识条目")
    @PostMapping
    public Result<KbEntryResponse> create(@Valid @RequestBody KbEntryRequest request) {
        return Result.ok(toResponse(kbService.create(new KbService.CreateCmd(request.module(),
                request.subModule(), request.slug(), request.tags(), request.relatedIds(),
                request.sortNo(), request.locale(), request.title(), request.content()))));
    }

    /** 更新条目。 */
    @Operation(summary = "更新知识条目")
    @PutMapping("/{id}")
    public Result<KbEntryResponse> update(@PathVariable long id,
                                          @Valid @RequestBody KbEntryRequest request) {
        return Result.ok(toResponse(kbService.update(id, new KbService.UpdateCmd(request.tags(),
                request.relatedIds(), request.status(), request.sortNo(), request.title(),
                request.content()), request.locale())));
    }

    /** 归档条目。 */
    @Operation(summary = "归档知识条目")
    @DeleteMapping("/{id}")
    public Result<Void> archive(@PathVariable long id) {
        kbService.archive(id);
        return Result.ok();
    }

    private KbEntryResponse toResponse(KbRepository.EntryView view) {
        return new KbEntryResponse(view.entry().getId(), view.entry().getModule(),
                view.entry().getSubModule(), view.entry().getSlug(), view.entry().getTagsJson(),
                view.entry().getRelatedIdsJson(), view.entry().getStatus(), view.entry().getSortNo(),
                view.locale(), view.title(), view.content());
    }
}
