/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.app.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.maas.admin.app.dto.QuotaDefaults;
import com.maas.admin.domain.entity.Tenant;
import com.maas.admin.domain.entity.UsageDaily;
import com.maas.admin.domain.repository.AlertRepository;
import com.maas.admin.domain.repository.TenantRepository;
import com.maas.admin.domain.repository.UsageRepository;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 配额服务：tenant.quota_json 读写、月度用量占比与阈值告警。
 *
 * <p>分层：app。</p>
 */
@Service
public class QuotaService {

    private static final BigDecimal WARN = BigDecimal.valueOf(80);
    private static final BigDecimal EXCEED = BigDecimal.valueOf(100);

    private final TenantRepository tenantRepository;
    private final UsageRepository usageRepository;
    private final AlertRepository alertRepository;
    private final SystemSettingService settingService;
    private final ObjectMapper objectMapper;

    public QuotaService(TenantRepository tenantRepository, UsageRepository usageRepository,
                        AlertRepository alertRepository, SystemSettingService settingService,
                        ObjectMapper objectMapper) {
        this.tenantRepository = tenantRepository;
        this.usageRepository = usageRepository;
        this.alertRepository = alertRepository;
        this.settingService = settingService;
        this.objectMapper = objectMapper;
    }

    /**
     * 可配置的默认配额（读取全局 system_setting：quota.default.cost_cents/tokens/gpu_hours）。
     *
     * @return 默认配额
     */
    public QuotaDefaults defaults() {
        return new QuotaDefaults(readDefaultYuan("quota.default.cost_yuan"),
                readDefaultLong("quota.default.tokens"),
                readDefaultLong("quota.default.gpu_hours"));
    }

    private BigDecimal readDefaultYuan(String key) {
        String value = settingService.resolve(0L, key);
        try {
            return value == null || value.isBlank() ? BigDecimal.ZERO : new BigDecimal(value);
        } catch (NumberFormatException ex) {
            return BigDecimal.ZERO;
        }
    }

    private long readDefaultLong(String key) {
        String value = settingService.resolve(0L, key);
        try {
            return value == null || value.isBlank() ? 0L : Math.round(Double.parseDouble(value));
        } catch (NumberFormatException ex) {
            return 0L;
        }
    }

    /** 当前账期。 */
    public static String period(LocalDate date) {
        return String.format("%04d-%02d", date.getYear(), date.getMonthValue());
    }

    /**
     * 读取配额 + 本月用量 + 占比。
     *
     * @param tenantId 租户
     * @return 视图
     */
    public Map<String, Object> get(long tenantId) {
        Tenant tenant = tenantRepository.findById(tenantId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "租户不存在"));
        Quota quota = parse(tenant.getQuotaJson());
        Map<String, BigDecimal[]> totals = usageRepository.monthTotals(tenantId,
                LocalDate.now().withDayOfMonth(1));
        BigDecimal totalCost = BigDecimal.ZERO;
        for (BigDecimal[] value : totals.values()) {
            totalCost = totalCost.add(value[1]);
        }
        BigDecimal tokens = quantity(totals, UsageDaily.METRIC_ASSISTANT_TOKENS);
        BigDecimal gpuHours = quantity(totals, UsageDaily.METRIC_GPU_SECONDS)
                .divide(BigDecimal.valueOf(3600), 4, RoundingMode.HALF_UP);
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("tenantId", tenantId);
        view.put("tenantName", tenant.getName());
        view.put("period", period(LocalDate.now()));
        view.put("quota", quota.toMap());
        view.put("usage", Map.of("costYuan", totalCost, "tokens", tokens, "gpuHours", gpuHours));
        view.put("percent", Map.of(
                "cost", percent(totalCost, quota.monthlyCostYuan()),
                "tokens", percent(tokens, quota.monthlyTokens()),
                "gpuHours", percent(gpuHours, quota.monthlyGpuHours())));
        return view;
    }

    /** 保存配额。 */
    @Transactional
    public Map<String, Object> update(long tenantId, JsonNode body) {
        Tenant tenant = tenantRepository.findById(tenantId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "租户不存在"));
        tenant.setQuotaJson(body == null ? "{}" : body.toString());
        tenantRepository.update(tenant);
        return get(tenantId);
    }

    /** 检查配额阈值并写告警（幂等）。 */
    public void checkAlerts(long tenantId) {
        Tenant tenant = tenantRepository.findById(tenantId).orElse(null);
        if (tenant == null) {
            return;
        }
        Quota quota = parse(tenant.getQuotaJson());
        Map<String, BigDecimal[]> totals = usageRepository.monthTotals(tenantId,
                LocalDate.now().withDayOfMonth(1));
        BigDecimal totalCost = BigDecimal.ZERO;
        for (BigDecimal[] value : totals.values()) {
            totalCost = totalCost.add(value[1]);
        }
        String period = period(LocalDate.now());
        check(tenantId, period, "cost", percent(totalCost, quota.monthlyCostYuan()));
        check(tenantId, period, "tokens",
                percent(quantity(totals, UsageDaily.METRIC_ASSISTANT_TOKENS), quota.monthlyTokens()));
        check(tenantId, period, "gpu_hours",
                percent(quantity(totals, UsageDaily.METRIC_GPU_SECONDS)
                        .divide(BigDecimal.valueOf(3600), 4, RoundingMode.HALF_UP),
                        quota.monthlyGpuHours()));
    }

    private void check(long tenantId, String period, String type, BigDecimal percent) {
        for (BigDecimal threshold : new BigDecimal[]{WARN, EXCEED}) {
            if (percent.compareTo(threshold) >= 0) {
                alertRepository.insertIfAbsent(tenantId, period, type, threshold, percent,
                        type + " 用量已达配额的 " + percent.setScale(1, RoundingMode.HALF_UP) + "%");
            }
        }
    }

    private static BigDecimal percent(BigDecimal actual, BigDecimal quota) {
        if (quota == null || quota.signum() <= 0) {
            return BigDecimal.ZERO;
        }
        return actual.multiply(BigDecimal.valueOf(100))
                .divide(quota, 2, RoundingMode.HALF_UP);
    }

    private static BigDecimal quantity(Map<String, BigDecimal[]> totals, String metric) {
        BigDecimal[] value = totals.get(metric);
        return value == null || value[0] == null ? BigDecimal.ZERO : value[0];
    }

    private Quota parse(String json) {
        if (json == null || json.isBlank()) {
            return new Quota(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);
        }
        try {
            JsonNode node = objectMapper.readTree(json);
            return new Quota(decimal(node, "monthlyCostYuan"), decimal(node, "monthlyTokens"),
                    decimal(node, "monthlyGpuHours"));
        } catch (Exception ex) {
            return new Quota(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);
        }
    }

    private static BigDecimal decimal(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || !value.isNumber() ? BigDecimal.ZERO : value.decimalValue();
    }

    /** 配额值对象。 */
    private record Quota(BigDecimal monthlyCostYuan, BigDecimal monthlyTokens,
                         BigDecimal monthlyGpuHours) {

        Map<String, Object> toMap() {
            return Map.of("monthlyCostYuan", monthlyCostYuan, "monthlyTokens", monthlyTokens,
                    "monthlyGpuHours", monthlyGpuHours);
        }
    }
}
