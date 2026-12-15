/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.scheduler.app.service;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * GPU 指标分区维护：按天创建分区、按保留期删除；PG advisory lock 防并发重复。
 *
 * <p>幂等：{@code CREATE TABLE IF NOT EXISTS ... PARTITION OF}；删除前跳过当天与 default 分区。</p>
 */
@Component
public class GpuMetricPartitionService {

    private static final Logger log = LoggerFactory.getLogger(GpuMetricPartitionService.class);
    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final long LOCK_KEY = 0x6770756d65747269L; // "gpumetri"

    private final JdbcTemplate jdbc;
    private final int retentionDays;
    private final int aheadDays;

    public GpuMetricPartitionService(JdbcTemplate jdbc,
                                     @Value("${maas.gpu.metric.retention-days:3}") int retentionDays,
                                     @Value("${maas.gpu.metric.partition-ahead-days:2}") int aheadDays) {
        this.jdbc = jdbc;
        this.retentionDays = Math.max(1, retentionDays);
        this.aheadDays = Math.max(1, aheadDays);
    }

    /** 周期维护（默认每小时）。 */
    @Scheduled(initialDelayString = "${maas.gpu.metric.partition-initial-delay-ms:15000}",
            fixedDelayString = "${maas.gpu.metric.partition-interval-ms:3600000}")
    public void maintain() {
        Boolean locked;
        try {
            locked = jdbc.queryForObject("SELECT pg_try_advisory_lock(?)", Boolean.class, LOCK_KEY);
        } catch (Exception ex) {  // noqa: BLE001
            log.warn("[GPU METRIC] advisory lock failed: {}", ex.getMessage());
            return;
        }
        if (!Boolean.TRUE.equals(locked)) {
            return;
        }
        try {
            LocalDate today = LocalDate.now();
            for (int i = 0; i <= aheadDays; i++) {
                ensurePartition(today.plusDays(i));
            }
            dropExpired(today);
        } catch (Exception ex) {  // noqa: BLE001
            log.warn("[GPU METRIC] partition maintain failed: {}", ex.getMessage());
        } finally {
            try {
                jdbc.queryForObject("SELECT pg_advisory_unlock(?)", Boolean.class, LOCK_KEY);
            } catch (Exception ignored) {  // noqa: BLE001
                // 忽略解锁失败
            }
        }
    }

    /** 确保某天分区存在（幂等；default 分区已有该范围数据时跳过）。 */
    private void ensurePartition(LocalDate day) {
        String name = "gpu_metric_" + day.format(FMT);
        String from = day + " 00:00:00+00";
        String to = day.plusDays(1) + " 00:00:00+00";
        try {
            jdbc.execute(String.format(
                    "CREATE TABLE IF NOT EXISTS %s PARTITION OF gpu_metric FOR VALUES FROM ('%s') TO ('%s')",
                    name, from, to));
        } catch (Exception ex) {  // noqa: BLE001
            // 例如 default 分区已含该范围数据；不影响写入（落 default）
            log.warn("[GPU METRIC] create partition {} skipped: {}", name, ex.getMessage());
        }
    }

    /** 删除早于保留期的分区（跳过当天与 default）。 */
    private void dropExpired(LocalDate today) {
        LocalDate cutoff = today.minusDays(retentionDays - 1L);
        List<String> partitions = jdbc.queryForList(
                "SELECT c.relname FROM pg_inherits i "
                        + "JOIN pg_class c ON c.oid = i.inhrelid "
                        + "JOIN pg_class p ON p.oid = i.inhparent "
                        + "WHERE p.relname = 'gpu_metric'", String.class);
        for (String name : partitions) {
            if (name == null || "gpu_metric_default".equals(name) || !name.startsWith("gpu_metric_")) {
                continue;
            }
            String suffix = name.substring("gpu_metric_".length());
            if (suffix.length() != 8) {
                continue;
            }
            try {
                LocalDate d = LocalDate.parse(suffix, FMT);
                if (d.isBefore(cutoff)) {
                    jdbc.execute("DROP TABLE IF EXISTS " + name);
                    log.info("[GPU METRIC] dropped partition {}", name);
                }
            } catch (Exception ignored) {  // noqa: BLE001
                // 名称非日期，跳过
            }
        }
    }
}
