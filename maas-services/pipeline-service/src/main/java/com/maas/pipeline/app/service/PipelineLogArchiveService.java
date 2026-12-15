/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.app.service;

import com.maas.common.minio.MinioTemplate;
import com.maas.pipeline.domain.entity.PipelineRunLog;
import com.maas.pipeline.domain.repository.PipelineLogRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import com.maas.common.core.tenant.TenantContext;
import com.maas.pipeline.domain.entity.PipelineRunLog;
import com.maas.pipeline.domain.repository.PipelineLogRepository;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.zip.GZIPInputStream;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPOutputStream;

/**
 * 流水线日志归档：热存超期后压缩上传 MinIO，成功后再删除数据库行。
 *
 * <p>分层：app。归档失败不删除数据，下一次任务重试。</p>
 */
@Service
public class PipelineLogArchiveService {

    private static final Logger log = LoggerFactory.getLogger(PipelineLogArchiveService.class);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyy/MM/dd");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HHmmss");

    private final PipelineLogRepository logRepository;
    private final MinioTemplate minioTemplate;
    private final int hotDays;
    private final String bucket;
    private final String prefix;

    public PipelineLogArchiveService(PipelineLogRepository logRepository,
                                     MinioTemplate minioTemplate,
                                     @Value("${maas.pipeline.log.hot-days:30}") int hotDays,
                                     @Value("${maas.pipeline.log.bucket:maas-artifacts}") String bucket,
                                     @Value("${maas.pipeline.log.prefix:pipeline-runs}") String prefix) {
        this.logRepository = logRepository;
        this.minioTemplate = minioTemplate;
        this.hotDays = Math.max(1, hotDays);
        this.bucket = bucket;
        this.prefix = prefix;
    }

    /**
     * 从 MinIO 恢复某运行的全部归档日志到热日志表。
     *
     * @param runId 运行 ID
     * @return 恢复行数
     */
    public int restore(String runId) {
        String base = prefix + "/" + TenantContext.getTenantId() + "/" + runId + "/logs/";
        int restored = 0;
        for (MinioTemplate.ObjectEntry entry : minioTemplate.listObjects(bucket, base)) {
            if (!entry.objectKey().endsWith(".log.gz")) {
                continue;
            }
            try (InputStream raw = minioTemplate.getObject(bucket, entry.objectKey());
                 GZIPInputStream gzip = new GZIPInputStream(raw);
                 BufferedReader reader = new BufferedReader(new InputStreamReader(gzip, StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    PipelineRunLog log = new PipelineRunLog();
                    log.setRunId(runId);
                    log.setStageKey(null);
                    log.setLine(line);
                    logRepository.append(log);
                    restored++;
                }
            } catch (Exception ex) {  // noqa: BLE001
                log.warn("[PIPELINE LOG RESTORE] run={} object={} failed: {}",
                        runId, entry.objectKey(), ex.getMessage());
            }
        }
        log.info("[PIPELINE LOG RESTORE] run={} rows={}", runId, restored);
        return restored;
    }

    /** 每日归档热日志。 */
    @Scheduled(cron = "${maas.pipeline.log.archive-cron:0 30 3 * * *}")
    public void archive() {
        OffsetDateTime cutoff = OffsetDateTime.now().minusDays(hotDays);
        int total = 0;
        while (true) {
            List<PipelineRunLog> rows = logRepository.listBefore(cutoff, 5000);
            if (rows.isEmpty()) {
                break;
            }
            Map<String, List<PipelineRunLog>> groups = new LinkedHashMap<>();
            for (PipelineRunLog row : rows) {
                String stage = row.getStageKey() == null ? "run" : row.getStageKey();
                String key = row.getTenantId() + "|" + row.getRunId() + "|" + stage;
                groups.computeIfAbsent(key, k -> new ArrayList<>()).add(row);
            }
            for (List<PipelineRunLog> group : groups.values()) {
                if (!archiveGroup(group)) {
                    log.warn("[PIPELINE LOG ARCHIVE] stop this round after upload failure");
                    return;
                }
            }
            total += rows.size();
            log.info("[PIPELINE LOG ARCHIVE] archived rows={}", total);
        }
    }

    private boolean archiveGroup(List<PipelineRunLog> rows) {
        PipelineRunLog first = rows.get(0);
        String stage = first.getStageKey() == null ? "run" : first.getStageKey();
        String date = OffsetDateTime.now().format(DAY);
        String objectKey = String.format("%s/%s/%s/logs/%s/%s-%s.log.gz",
                prefix, first.getTenantId(), first.getRunId(), date,
                stage, OffsetDateTime.now().format(TIME));
        try {
            byte[] data = gzip(rows);
            minioTemplate.ensureBucket(bucket);
            minioTemplate.putObject(bucket, objectKey, new ByteArrayInputStream(data), data.length,
                    "application/gzip");
            List<Long> ids = rows.stream().map(PipelineRunLog::getId).toList();
            logRepository.deleteByIds(ids);
            return true;
        } catch (Exception ex) {  // noqa: BLE001
            log.warn("[PIPELINE LOG ARCHIVE] failed run={} stage={}: {}",
                    first.getRunId(), stage, ex.getMessage());
            return false;
        }
    }

    private static byte[] gzip(List<PipelineRunLog> rows) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(out)) {
            for (PipelineRunLog row : rows) {
                gzip.write((row.getLine() == null ? "" : row.getLine()).getBytes(StandardCharsets.UTF_8));
                gzip.write('\n');
            }
        }
        return out.toByteArray();
    }
}
