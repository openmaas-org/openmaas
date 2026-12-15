/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.scheduler;

import com.maas.scheduler.adapter.web.dto.GpuLeaseView;
import com.maas.scheduler.adapter.web.dto.GpuTaskContextRequest;
import com.maas.scheduler.app.service.GpuTaskContextService;
import java.time.OffsetDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/** 任务上下文：imagegen / compression 映射与缺失 schema 降级。 */
@Testcontainers
class GpuTaskContextServiceTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:15")
            .withDatabaseName("maas").withUsername("maas").withPassword("maas");

    private JdbcTemplate jdbc;
    private GpuTaskContextService service;

    @BeforeEach
    void setUp() {
        DriverManagerDataSource ds = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        jdbc = new JdbcTemplate(ds);
        jdbc.execute("DROP SCHEMA IF EXISTS serving CASCADE");
        jdbc.execute("DROP SCHEMA IF EXISTS compress CASCADE");
        jdbc.execute("DROP SCHEMA IF EXISTS training CASCADE");
        jdbc.execute("CREATE SCHEMA serving");
        jdbc.execute("CREATE SCHEMA compress");
        jdbc.execute("CREATE SCHEMA training");
        jdbc.execute("CREATE SCHEMA IF NOT EXISTS gpu");
        jdbc.execute("""
                CREATE TABLE IF NOT EXISTS gpu.gpu_task_context (
                  tenant_id BIGINT, task_id VARCHAR(160), runtime_type VARCHAR(64),
                  worker_id VARCHAR(128), kind VARCHAR(32), title VARCHAR(256), subtitle TEXT,
                  phase VARCHAR(32), progress SMALLINT, actual_vram_mb BIGINT,
                  peak_vram_mb BIGINT, started_at TIMESTAMPTZ, finished_at TIMESTAMPTZ,
                  ref_url VARCHAR(512), metadata_json JSONB, source VARCHAR(16),
                  updated_at TIMESTAMPTZ DEFAULT now(), PRIMARY KEY (tenant_id, task_id))
                """);
        service = new GpuTaskContextService(jdbc);
    }

    @Test
    void imagegenAndCompressionContextsAreMapped() {
        jdbc.execute("""
                CREATE TABLE serving.imagegen_task (
                  id BIGINT PRIMARY KEY, tenant_id BIGINT, worker_id VARCHAR(64), status VARCHAR(16), prompt TEXT,
                  model_id VARCHAR(128), width INT, height INT, steps INT, seed BIGINT,
                  progress INT, phase VARCHAR(32), current_step INT, total_steps INT,
                  started_at TIMESTAMPTZ, updated_at TIMESTAMPTZ)
                """);
        jdbc.update("""
                INSERT INTO serving.imagegen_task VALUES
                (1, 0, 'w-image', 'running', 'a cyberpunk city', 'qwen-image', 1024, 1024,
                 20, 7, 55, 'running', 11, 20, now(), now())
                """);
        jdbc.execute("""
                CREATE TABLE compress.compression_job (
                  id BIGINT PRIMARY KEY, tenant_id BIGINT, name VARCHAR(128), method VARCHAR(16), target_quant VARCHAR(16),
                  source_model_id BIGINT, source_artifact_id BIGINT, engine_job_id VARCHAR(64),
                  progress SMALLINT, status VARCHAR(16), started_at TIMESTAMPTZ, updated_at TIMESTAMPTZ)
                """);
        jdbc.update("""
                INSERT INTO compress.compression_job VALUES
                (55, 0, 'qwen-prune', 'prune', 'int4', 100, NULL, 'engine-55', 30, 'running', now(), now())
                """);

        GpuLeaseView image = service.enrich(0, List.of(lease("imagegen:residency", "w-image",
                "imagegen-worker", "RESIDENCY"))).get(0);
        assertNotNull(image.taskContext());
        assertEquals("图像生成", image.taskContext().title());
        assertEquals(55, image.taskContext().progress());
        assertEquals("a cyberpunk city", image.taskContext().subtitle());
        assertEquals("/imagegen?taskId=1", image.taskContext().refUrl());

        GpuLeaseView compress = service.enrich(0, List.of(lease("compress:55", "w-compress",
                "model-compressor", "TASK"))).get(0);
        assertNotNull(compress.taskContext());
        assertEquals("压缩任务：qwen-prune", compress.taskContext().title());
        assertEquals("/compress/55", compress.taskContext().refUrl());

        service.upsert(0, new GpuTaskContextRequest("compress:55", "model-compressor",
                "w-compress", "compress", "压缩任务：运行时上报", "gptq → int4", "running",
                66, 1234L, 2048L, OffsetDateTime.now(), null, "/compress/55",
                java.util.Map.of("方法", "gptq")));
        GpuLeaseView stored = service.enrich(0, List.of(lease("compress:55", "w-compress",
                "model-compressor", "TASK"))).get(0);
        assertEquals("压缩任务：运行时上报", stored.taskContext().title());
        assertEquals(1234L, stored.taskContext().actualVramMb());
        assertEquals(2048L, stored.taskContext().peakVramMb());

        jdbc.execute("""
                CREATE TABLE training.training_job (
                  id BIGINT PRIMARY KEY, tenant_id BIGINT, name VARCHAR(128), method VARCHAR(16),
                  progress SMALLINT, status VARCHAR(16), started_at TIMESTAMPTZ,
                  updated_at TIMESTAMPTZ, base_model_id BIGINT, dataset_id BIGINT)
                """);
        jdbc.update("""
                INSERT INTO training.training_job VALUES
                (77, 0, 'lora-e2e', 'lora', 42, 'running', now(), now(), 100, 200)
                """);
        service = new GpuTaskContextService(jdbc);
        GpuLeaseView training = service.enrich(0, List.of(lease("training:77", "w-train",
                "model-trainer", "TASK"))).get(0);
        assertNotNull(training.taskContext());
        assertEquals("训练任务：lora-e2e", training.taskContext().title());

        jdbc.execute("""
                CREATE TABLE serving.inference_instance (
                  id BIGINT PRIMARY KEY, tenant_id BIGINT, name VARCHAR(128), status VARCHAR(16),
                  engine VARCHAR(16), base_model_id BIGINT, artifact_id BIGINT,
                  started_at TIMESTAMPTZ, updated_at TIMESTAMPTZ)
                """);
        jdbc.update("""
                INSERT INTO serving.inference_instance VALUES
                (88, 0, 'qwen-endpoint', 'running', 'vllm', 100, 300, now(), now())
                """);
        service = new GpuTaskContextService(jdbc);
        GpuLeaseView inference = service.enrich(0, List.of(lease("inference:88", "w-infer",
                "model-inference-worker", "RESIDENCY"))).get(0);
        assertNotNull(inference.taskContext());
        assertEquals("推理实例：qwen-endpoint", inference.taskContext().title());
    }

    @Test
    void missingSchemasKeepLeaseUnchanged() {
        GpuLeaseView lease = lease("compress:99", "w", "model-compressor", "TASK");
        GpuLeaseView out = service.enrich(0, List.of(lease)).get(0);
        assertNull(out.taskContext());
    }

    private static GpuLeaseView lease(String taskId, String workerId, String runtime, String leaseType) {
        OffsetDateTime now = OffsetDateTime.now();
        return new GpuLeaseView(1L, taskId, workerId, runtime, "n1", 0, 4096, 50,
                "RESERVED", leaseType, null, null, now.plusMinutes(5), now, null, null,
                null, null, null, null, 2048L, 4096L, 65536L, now, null,
                "host1", "task", "allocation", null, null);
    }
}
