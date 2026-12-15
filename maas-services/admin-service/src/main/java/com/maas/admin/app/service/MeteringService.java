/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.app.service;

import com.maas.admin.domain.entity.UsageDaily;
import com.maas.admin.domain.repository.UsageRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;

/**
 * 计量服务：按天汇总各租户用量与成本。
 *
 * <p>分层：app。数据源跨 schema（assistant/training/gpu），表缺失时降级为 0 不阻断。</p>
 */
@Service
public class MeteringService {

    private static final Logger log = LoggerFactory.getLogger(MeteringService.class);
    private static final BigDecimal THOUSAND = BigDecimal.valueOf(1000);
    private static final BigDecimal HOUR = BigDecimal.valueOf(3600);

    private final JdbcTemplate jdbc;
    private final UsageRepository usageRepository;
    private final SystemSettingService settingService;
    private final QuotaService quotaService;

    public MeteringService(JdbcTemplate jdbc, UsageRepository usageRepository,
                           SystemSettingService settingService, QuotaService quotaService) {
        this.jdbc = jdbc;
        this.usageRepository = usageRepository;
        this.settingService = settingService;
        this.quotaService = quotaService;
    }

    /** 汇总所有租户指定日期的用量并检查配额。 */
    public int refresh(LocalDate date) {
        OffsetDateTime start = date.atStartOfDay(ZoneId.systemDefault()).toOffsetDateTime();
        OffsetDateTime end = start.plusDays(1);
        List<Long> tenants = jdbc.queryForList("SELECT id FROM tenant", Long.class);
        BigDecimal calls = priceYuan("price.assistant.call_yuan");
        BigDecimal tokensPerK = priceYuan("price.assistant.token_k_yuan");
        BigDecimal trainingHour = priceYuan("price.training.hour_yuan");
        BigDecimal gpuHour = priceYuan("price.gpu.hour_yuan");
        for (Long tenantId : tenants) {
            long[] assistant = assistantUsage(tenantId, start, end);
            BigDecimal trainingSeconds = trainingSeconds(tenantId, start, end);
            BigDecimal gpuSeconds = gpuSeconds(tenantId, start, end);
            upsert(tenantId, date, UsageDaily.METRIC_ASSISTANT_CALLS,
                    BigDecimal.valueOf(assistant[0]),
                    BigDecimal.valueOf(assistant[0]).multiply(calls));
            upsert(tenantId, date, UsageDaily.METRIC_ASSISTANT_TOKENS,
                    BigDecimal.valueOf(assistant[1]),
                    BigDecimal.valueOf(assistant[1]).divide(THOUSAND, 6, RoundingMode.HALF_UP)
                            .multiply(tokensPerK));
            upsert(tenantId, date, UsageDaily.METRIC_TRAINING_SECONDS, trainingSeconds,
                    trainingSeconds.divide(HOUR, 6, RoundingMode.HALF_UP).multiply(trainingHour));
            upsert(tenantId, date, UsageDaily.METRIC_GPU_SECONDS, gpuSeconds,
                    gpuSeconds.divide(HOUR, 6, RoundingMode.HALF_UP).multiply(gpuHour));
            quotaService.checkAlerts(tenantId);
        }
        log.info("[METERING] refreshed date={} tenants={}", date, tenants.size());
        return tenants.size();
    }

    private void upsert(long tenantId, LocalDate date, String metric, BigDecimal quantity,
                        BigDecimal costYuan) {
        usageRepository.upsert(tenantId, date, metric, quantity,
                costYuan.setScale(4, RoundingMode.HALF_UP));
    }

    private BigDecimal priceYuan(String key) {
        String value = settingService.resolve(0L, key);
        try {
            return value == null || value.isBlank()
                    ? BigDecimal.ZERO : new BigDecimal(value);
        } catch (NumberFormatException ex) {
            return BigDecimal.ZERO;
        }
    }

    private long[] assistantUsage(long tenantId, OffsetDateTime start, OffsetDateTime end) {
        try {
            return jdbc.queryForObject("SELECT count(*) AS calls,"
                            + " coalesce(sum(coalesce(prompt_tokens,0)+coalesce(completion_tokens,0)),0) AS tokens"
                            + " FROM assistant.message WHERE tenant_id=? AND deleted=0"
                            + " AND created_at>=? AND created_at<?",
                    (rs, i) -> new long[]{rs.getLong("calls"), rs.getLong("tokens")},
                    tenantId, start, end);
        } catch (Exception ex) {
            log.debug("[METERING] assistant source unavailable: {}", ex.getMessage());
            return new long[]{0, 0};
        }
    }

    private BigDecimal trainingSeconds(long tenantId, OffsetDateTime start, OffsetDateTime end) {
        try {
            BigDecimal seconds = jdbc.queryForObject(
                    "SELECT coalesce(sum(extract(epoch from (least(coalesce(finished_at, now()), ?)"
                            + " - greatest(started_at, ?)))),0) FROM training.training_job"
                            + " WHERE tenant_id=? AND status='succeeded' AND started_at IS NOT NULL"
                            + " AND started_at<? AND coalesce(finished_at, now())>?",
                    BigDecimal.class, end, start, tenantId, end, start);
            return seconds == null ? BigDecimal.ZERO : seconds;
        } catch (Exception ex) {
            log.debug("[METERING] training source unavailable: {}", ex.getMessage());
            return BigDecimal.ZERO;
        }
    }

    private BigDecimal gpuSeconds(long tenantId, OffsetDateTime start, OffsetDateTime end) {
        try {
            BigDecimal seconds = jdbc.queryForObject(
                    "SELECT coalesce(sum(extract(epoch from (least(coalesce(released_at, now()), ?)"
                            + " - greatest(created_at, ?)))),0) FROM gpu.gpu_allocation"
                            + " WHERE tenant_id=? AND created_at<? AND coalesce(released_at, now())>?",
                    BigDecimal.class, end, start, tenantId, end, start);
            return seconds == null ? BigDecimal.ZERO : seconds;
        } catch (Exception ex) {
            log.debug("[METERING] gpu source unavailable: {}", ex.getMessage());
            return BigDecimal.ZERO;
        }
    }
}
