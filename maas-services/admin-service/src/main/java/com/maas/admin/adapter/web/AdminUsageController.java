/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.adapter.web;

import com.maas.admin.app.service.MeteringService;
import com.maas.admin.domain.entity.UsageDaily;
import com.maas.admin.domain.repository.UsageRepository;
import com.maas.admin.domain.vo.RoleCodes;
import com.maas.common.core.result.Result;
import com.maas.common.web.security.RequireRole;
import com.maas.common.web.security.UserContext;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 用量查询与刷新接口。
 *
 * <p>分层：adapter/web。</p>
 */
@Tag(name = "管理-用量")
@RestController
@RequestMapping("/api/v1/admin/usage")
@RequireRole({RoleCodes.PLATFORM_ADMIN, RoleCodes.TENANT_ADMIN})
public class AdminUsageController {

    private final UsageRepository usageRepository;
    private final MeteringService meteringService;

    public AdminUsageController(UsageRepository usageRepository, MeteringService meteringService) {
        this.usageRepository = usageRepository;
        this.meteringService = meteringService;
    }

    /** 时间段用量。 */
    @Operation(summary = "查询用量")
    @GetMapping
    public Result<Map<String, Object>> list(
            @RequestParam(required = false) Long tenantId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        long scope = scopeTenant(tenantId);
        LocalDate start = from == null ? LocalDate.now().withDayOfMonth(1) : from;
        LocalDate end = to == null ? LocalDate.now() : to;
        List<UsageDaily> rows = usageRepository.listRange(scope, start, end);
        Map<String, BigDecimal[]> totals = usageRepository.monthTotals(scope,
                LocalDate.now().withDayOfMonth(1));
        Map<String, Object> totalView = new LinkedHashMap<>();
        BigDecimal costSum = BigDecimal.ZERO;
        for (Map.Entry<String, BigDecimal[]> entry : totals.entrySet()) {
            totalView.put(entry.getKey(), entry.getValue()[0]);
            costSum = costSum.add(entry.getValue()[1]);
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("records", rows);
        data.put("total", rows.size());
        data.put("totals", totalView);
        data.put("costYuan", costSum);
        return Result.ok(data);
    }

    /** 手动刷新（按日；缺省昨天）。 */
    @Operation(summary = "刷新用量统计")
    @PostMapping("/refresh")
    public Result<Integer> refresh(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return Result.ok(meteringService.refresh(date == null ? LocalDate.now().minusDays(1) : date));
    }

    private long scopeTenant(Long tenantId) {
        if (UserContext.isPlatformAdmin()) {
            return tenantId == null ? 0L : tenantId;
        }
        Long own = UserContext.get() == null ? null : UserContext.get().getTenantId();
        return own == null ? 0L : own;
    }
}
