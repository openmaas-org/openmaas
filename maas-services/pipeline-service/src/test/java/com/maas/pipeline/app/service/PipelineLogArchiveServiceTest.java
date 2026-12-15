/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.app.service;

import com.maas.common.minio.MinioTemplate;
import com.maas.pipeline.domain.entity.PipelineRunLog;
import com.maas.pipeline.domain.repository.PipelineLogRepository;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.time.OffsetDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 日志归档测试。 */
class PipelineLogArchiveServiceTest {

    @Test
    void archivesAndDeletesAfterUpload() {
        PipelineLogRepository repository = mock(PipelineLogRepository.class);
        MinioTemplate minio = mock(MinioTemplate.class);
        PipelineRunLog log = new PipelineRunLog();
        log.setId(1L);
        log.setTenantId(0L);
        log.setRunId("run-1");
        log.setStageKey("TRAINING");
        log.setSeq(1);
        log.setLine("hello");
        log.setCreatedAt(OffsetDateTime.now().minusDays(40));
        when(repository.listBefore(any(), eq(5000))).thenReturn(List.of(log), List.of());
        when(repository.deleteByIds(any())).thenReturn(1);

        PipelineLogArchiveService service =
                new PipelineLogArchiveService(repository, minio, 30, "maas-artifacts", "pipeline-runs");
        service.archive();

        verify(minio).ensureBucket("maas-artifacts");
        verify(minio).putObject(eq("maas-artifacts"), anyString(),
                any(InputStream.class), anyLong(), eq("application/gzip"));
        verify(repository).deleteByIds(List.of(1L));
    }
}
