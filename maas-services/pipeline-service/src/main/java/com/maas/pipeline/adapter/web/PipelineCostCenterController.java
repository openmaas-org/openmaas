/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.adapter.web;

import com.maas.common.core.result.Result;
import com.maas.common.web.security.RequirePermission;
import com.maas.pipeline.app.service.PipelineCostCenterService;
import com.maas.pipeline.domain.entity.PipelineCostCenter;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * 成本中心与预算接口。
 *
 * <p>分层：adapter/web。</p>
 */
@Tag(name = "AI 训推流水线-成本中心", description = "部门/项目树与预算")
@RestController
@RequestMapping("/api/v1/pipeline")
@RequirePermission(module = "pipeline", action = "read")
public class PipelineCostCenterController {

    private final PipelineCostCenterService service;

    public PipelineCostCenterController(PipelineCostCenterService service) {
        this.service = service;
    }

    /** 成本中心列表。 */
    @Operation(summary = "查询成本中心")
    @GetMapping("/cost-centers")
    public Result<List<PipelineCostCenter>> centers() {
        return Result.ok(service.list());
    }

    /** 创建成本中心。 */
    @Operation(summary = "创建成本中心")
    @RequirePermission(module = "pipeline", action = "update")
    @PostMapping("/cost-centers")
    public Result<PipelineCostCenter> create(@RequestBody PipelineCostCenter center) {
        return Result.ok(service.create(center));
    }

    /** 更新成本中心。 */
    @Operation(summary = "更新成本中心")
    @RequirePermission(module = "pipeline", action = "update")
    @PutMapping("/cost-centers/{id}")
    public Result<Void> update(@PathVariable Long id, @RequestBody PipelineCostCenter center) {
        service.update(id, center);
        return Result.ok(null);
    }

    /** 删除成本中心。 */
    @Operation(summary = "删除成本中心")
    @RequirePermission(module = "pipeline", action = "update")
    @DeleteMapping("/cost-centers/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return Result.ok(null);
    }

    /** 预算列表。 */
    @Operation(summary = "查询预算")
    @GetMapping("/budgets")
    public Result<List<Map<String, Object>>> budgets(@RequestParam String periodMonth) {
        return Result.ok(service.budgets(periodMonth));
    }

    /** 预算使用汇总。 */
    @Operation(summary = "查询预算使用汇总")
    @GetMapping("/budgets/summary")
    public Result<List<Map<String, Object>>> summary(@RequestParam String periodMonth) {
        return Result.ok(service.summary(periodMonth));
    }

    /** 设置预算。 */
    @Operation(summary = "设置预算")
    @RequirePermission(module = "pipeline", action = "update")
    @PutMapping("/budgets")
    public Result<Void> setBudget(@RequestParam Long costCenterId,
                                  @RequestParam String periodMonth,
                                  @RequestParam BigDecimal amountCny) {
        service.setBudget(costCenterId, periodMonth, amountCny);
        return Result.ok(null);
    }
}
