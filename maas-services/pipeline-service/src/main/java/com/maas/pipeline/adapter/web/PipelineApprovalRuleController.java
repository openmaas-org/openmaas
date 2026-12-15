/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.adapter.web;

import com.maas.common.core.result.Result;
import com.maas.common.web.security.RequirePermission;
import com.maas.pipeline.domain.entity.PipelineApprovalRule;
import com.maas.pipeline.domain.repository.PipelineApprovalRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 自动审批规则接口。
 *
 * <p>分层：adapter/web。</p>
 */
@Tag(name = "AI 训推流水线-审批规则", description = "按路径/预估成本自动要求审批")
@RestController
@RequestMapping("/api/v1/pipeline/approval-rules")
@RequirePermission(module = "pipeline", action = "read")
public class PipelineApprovalRuleController {

    private final PipelineApprovalRepository repository;

    public PipelineApprovalRuleController(PipelineApprovalRepository repository) {
        this.repository = repository;
    }

    /** 规则列表。 */
    @Operation(summary = "查询审批规则")
    @GetMapping
    public Result<List<PipelineApprovalRule>> list() {
        return Result.ok(repository.listRules());
    }

    /** 创建规则。 */
    @Operation(summary = "创建审批规则")
    @RequirePermission(module = "pipeline", action = "update")
    @PostMapping
    public Result<PipelineApprovalRule> create(@RequestBody PipelineApprovalRule rule) {
        return Result.ok(repository.saveRule(rule));
    }

    /** 更新规则。 */
    @Operation(summary = "更新审批规则")
    @RequirePermission(module = "pipeline", action = "update")
    @PutMapping("/{id}")
    public Result<Void> update(@PathVariable Long id, @RequestBody PipelineApprovalRule rule) {
        rule.setId(id);
        repository.updateRule(rule);
        return Result.ok(null);
    }

    /** 删除规则。 */
    @Operation(summary = "删除审批规则")
    @RequirePermission(module = "pipeline", action = "update")
    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        repository.deleteRule(id);
        return Result.ok(null);
    }
}
