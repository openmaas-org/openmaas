/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.scheduler.app.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.scheduler.adapter.web.dto.GpuLeaseView;
import com.maas.scheduler.adapter.web.dto.GpuTaskContext;
import com.maas.scheduler.adapter.web.dto.GpuTaskContextRequest;
import java.sql.Timestamp;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * GPU 任务上下文解析：只读聚合 imagegen / compression / translation / training / inference 摘要。
 *
 * <p>与 scheduler 共用 PostgreSQL，按运行时批量查询，避免列表 N+1；schema 不存在时静默降级。
 * 任务详情只在管理员 GPU 租约页展示，不在邮件或公开日志输出。</p>
 */
@Service
public class GpuTaskContextService {

    private static final Logger log = LoggerFactory.getLogger(GpuTaskContextService.class);
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final int MAX_SUBTITLE = 160;

    private final JdbcTemplate jdbc;
    private volatile Boolean imagegenAvailable;
    private volatile Boolean compressAvailable;
    private volatile Boolean trainingAvailable;
    private volatile Boolean inferenceAvailable;
    private volatile Boolean storedAvailable;

    public GpuTaskContextService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * 批量为租约附加任务上下文。
     *
     * @param tenantId 租户
     * @param leases   租约视图
     * @return 附加上下文后的视图
     */
    public List<GpuLeaseView> enrich(long tenantId, List<GpuLeaseView> leases) {
        if (leases == null || leases.isEmpty()) {
            return leases == null ? List.of() : leases;
        }
        StoredContexts stored = storedContexts(tenantId);
        Map<String, GpuTaskContext> imagegen = imagegenContexts(tenantId);
        Map<String, GpuTaskContext> compress = compressContexts(tenantId);
        Map<String, GpuTaskContext> training = trainingContexts(tenantId);
        Map<String, GpuTaskContext> inference = inferenceContexts(tenantId);
        List<GpuLeaseView> out = new ArrayList<>(leases.size());
        for (GpuLeaseView lease : leases) {
            // 基础进程租约只表达准入预留，不应挂载到具体任务上下文。
            if ("WORKER_BASE".equals(lease.leaseType())) {
                out.add(lease);
                continue;
            }
            GpuTaskContext context = stored.byTask().get(lease.taskId());
            if (context == null && lease.runtimeType() != null
                    && lease.runtimeType().contains("imagegen")) {
                context = stored.byWorker().get(lease.workerId());
            }
            if (context == null) {
                context = contextFor(lease, imagegen, compress, training, inference);
            }
            out.add(context == null ? lease : lease.withTaskContext(context));
        }
        return out;
    }

    /** 按租约选择任务上下文。 */
    private static GpuTaskContext contextFor(GpuLeaseView lease,
                                             Map<String, GpuTaskContext> imagegen,
                                             Map<String, GpuTaskContext> compress,
                                             Map<String, GpuTaskContext> training,
                                             Map<String, GpuTaskContext> inference) {
        if ("WORKER_BASE".equals(lease.leaseType())) {
            return null;
        }
        if (lease.runtimeType() != null && lease.runtimeType().contains("imagegen")) {
            return imagegen.get(lease.workerId());
        }
        String taskId = lease.taskId();
        if (taskId == null) {
            return null;
        }
        if (taskId.startsWith("compress:")) {
            return compress.get(taskId.substring("compress:".length()));
        }
        if (taskId.startsWith("training:")) {
            return training.get(taskId.substring("training:".length()));
        }
        if (taskId.startsWith("inference:")) {
            return inference.get(taskId.substring("inference:".length()));
        }
        if (taskId.startsWith("translation:")) {
            return translationContext(taskId.substring("translation:".length()));
        }
        return null;
    }

    /**
     * 运行时任务上下文 upsert；失败只记录，不影响租约主链路。
     *
     * @param tenantId 租户
     * @param request  上报内容
     */
    public void upsert(long tenantId, GpuTaskContextRequest request) {
        if (request == null || request.taskId() == null || request.taskId().isBlank()
                || request.kind() == null || request.kind().isBlank()) {
            return;
        }
        String metadata;
        try {
            metadata = JSON.writeValueAsString(request.metadata() == null
                    ? Map.of() : request.metadata());
        } catch (Exception ex) {  // noqa: BLE001
            metadata = "{}";
        }
        jdbc.update("""
                INSERT INTO gpu.gpu_task_context
                  (tenant_id, task_id, runtime_type, worker_id, kind, title, subtitle, phase,
                   progress, actual_vram_mb, peak_vram_mb, started_at, finished_at, ref_url,
                   metadata_json, source, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, 'runtime', now())
                ON CONFLICT (tenant_id, task_id) DO UPDATE SET
                  runtime_type=EXCLUDED.runtime_type, worker_id=EXCLUDED.worker_id,
                  kind=EXCLUDED.kind, title=EXCLUDED.title, subtitle=EXCLUDED.subtitle,
                  phase=EXCLUDED.phase, progress=EXCLUDED.progress,
                  actual_vram_mb=EXCLUDED.actual_vram_mb, peak_vram_mb=EXCLUDED.peak_vram_mb,
                  started_at=COALESCE(EXCLUDED.started_at, gpu.gpu_task_context.started_at),
                  finished_at=EXCLUDED.finished_at,
                  ref_url=EXCLUDED.ref_url, metadata_json=EXCLUDED.metadata_json,
                  source='runtime', updated_at=now()
                """, tenantId, truncate(request.taskId(), 160), truncate(request.runtimeType(), 64),
                truncate(request.workerId(), 128), truncate(request.kind(), 32),
                truncate(request.title(), 256), truncate(request.subtitle(), 4096),
                truncate(request.phase(), 32), request.progress(), request.actualVramMb(),
                request.peakVramMb(), request.startedAt(), request.finishedAt(),
                truncate(request.refUrl(), 512), metadata);
    }

    /** 已落库的运行时上下文；按任务 ID 和 worker 建索引。 */
    private StoredContexts storedContexts(long tenantId) {
        if (!storedAvailable()) {
            return new StoredContexts(Map.of(), Map.of());
        }
        try {
            List<Map<String, Object>> rows = jdbc.queryForList("""
                    SELECT task_id, worker_id, kind, title, subtitle, phase, progress,
                           actual_vram_mb, peak_vram_mb, started_at, finished_at, updated_at, ref_url,
                           metadata_json::text AS metadata_json
                    FROM gpu.gpu_task_context
                    WHERE tenant_id=? AND updated_at >= now() - interval '7 days'
                    ORDER BY updated_at DESC
                    """, tenantId);
            Map<String, GpuTaskContext> byTask = new LinkedHashMap<>();
            Map<String, GpuTaskContext> byWorker = new LinkedHashMap<>();
            for (Map<String, Object> row : rows) {
                GpuTaskContext context = storedContext(row);
                byTask.putIfAbsent(text(row.get("task_id")), context);
                String worker = text(row.get("worker_id"));
                if (worker != null) {
                    byWorker.putIfAbsent(worker, context);
                }
            }
            return new StoredContexts(byTask, byWorker);
        } catch (DataAccessException ex) {  // noqa: BLE001
            storedAvailable = false;
            log.warn("[GPU TASK CONTEXT] stored query failed: {}", ex.getMessage());
            return new StoredContexts(Map.of(), Map.of());
        }
    }

    /** 映射运行时上报行。 */
    private static GpuTaskContext storedContext(Map<String, Object> row) {
        Map<String, String> facts = new LinkedHashMap<>();
        String raw = text(row.get("metadata_json"));
        if (raw != null) {
            try {
                Map<?, ?> map = JSON.readValue(raw, Map.class);
                for (Map.Entry<?, ?> entry : map.entrySet()) {
                    facts.put(String.valueOf(entry.getKey()), String.valueOf(entry.getValue()));
                }
            } catch (Exception ignored) {  // noqa: BLE001 - 元数据损坏不阻断上下文
                facts = Map.of();
            }
        }
        return new GpuTaskContext(text(row.get("kind")), text(row.get("title")),
                text(row.get("subtitle")), text(row.get("phase")), intValueOrNull(row.get("progress")),
                time(row.get("started_at")), time(row.get("updated_at")), text(row.get("ref_url")),
                facts, longOrNull(row.get("actual_vram_mb")), longOrNull(row.get("peak_vram_mb")),
                time(row.get("finished_at")));
    }

    /** 查询 imagegen 活跃任务，按 worker 去重。 */
    private Map<String, GpuTaskContext> imagegenContexts(long tenantId) {
        if (!imagegenAvailable()) {
            return Map.of();
        }
        try {
            List<Map<String, Object>> rows = jdbc.queryForList("""
                    SELECT id, worker_id, status, prompt, model_id, width, height, steps, seed,
                           progress, phase, current_step, total_steps, started_at, updated_at
                    FROM serving.imagegen_task
                    WHERE tenant_id=? AND status IN ('leased','loading','running','postprocessing')
                    ORDER BY updated_at DESC
                    """, tenantId);
            Map<String, GpuTaskContext> out = new LinkedHashMap<>();
            for (Map<String, Object> row : rows) {
                String worker = text(row.get("worker_id"));
                if (worker == null || out.containsKey(worker)) {
                    continue;
                }
                out.put(worker, imagegenContext(row));
            }
            return out;
        } catch (DataAccessException ex) {  // noqa: BLE001 - 任务上下文失败不影响租约
            imagegenAvailable = false;
            log.warn("[GPU TASK CONTEXT] imagegen query failed: {}", ex.getMessage());
            return Map.of();
        }
    }

    /** 构造 imagegen 上下文。 */
    private static GpuTaskContext imagegenContext(Map<String, Object> row) {
        Map<String, String> facts = new LinkedHashMap<>();
        facts.put("模型", text(row.get("model_id")));
        facts.put("尺寸", text(row.get("width")) + "×" + text(row.get("height")));
        facts.put("步数", text(row.get("steps")));
        if (text(row.get("seed")) != null) {
            facts.put("Seed", text(row.get("seed")));
        }
        int progress = intValue(row.get("progress"));
        if (progress == 0 && intValue(row.get("total_steps")) > 0) {
            progress = Math.round(intValue(row.get("current_step")) * 100f
                    / intValue(row.get("total_steps")));
        }
        return new GpuTaskContext("imagegen", "图像生成",
                truncate(text(row.get("prompt")), MAX_SUBTITLE),
                text(row.get("phase")) == null ? text(row.get("status")) : text(row.get("phase")),
                progress, time(row.get("started_at")), time(row.get("updated_at")),
                "/imagegen?taskId=" + text(row.get("id")), facts, null, null, null);
    }

    /** 查询压缩活跃任务，按数字任务 ID 映射。 */
    private Map<String, GpuTaskContext> compressContexts(long tenantId) {
        if (!compressAvailable()) {
            return Map.of();
        }
        try {
            List<Map<String, Object>> rows = jdbc.queryForList("""
                    SELECT id, name, method, target_quant, source_model_id, source_artifact_id,
                           engine_job_id, progress, status, started_at, updated_at
                    FROM compress.compression_job
                    WHERE tenant_id=? AND status IN ('pending','queued','running')
                    ORDER BY updated_at DESC
                    """, tenantId);
            Map<String, GpuTaskContext> out = new LinkedHashMap<>();
            for (Map<String, Object> row : rows) {
                GpuTaskContext context = compressContext(row);
                String id = text(row.get("id"));
                out.put(id, context);
                String engineId = text(row.get("engine_job_id"));
                if (engineId != null) {
                    out.putIfAbsent(engineId, context);
                }
            }
            return out;
        } catch (DataAccessException ex) {  // noqa: BLE001
            compressAvailable = false;
            log.warn("[GPU TASK CONTEXT] compress query failed: {}", ex.getMessage());
            return Map.of();
        }
    }

    /** 构造压缩上下文。 */
    private static GpuTaskContext compressContext(Map<String, Object> row) {
        Map<String, String> facts = new LinkedHashMap<>();
        facts.put("方法", text(row.get("method")));
        facts.put("目标量化", text(row.get("target_quant")));
        facts.put("源模型", text(row.get("source_model_id")));
        facts.put("源制品", text(row.get("source_artifact_id")));
        String id = text(row.get("id"));
        String name = text(row.get("name"));
        return new GpuTaskContext("compress", "压缩任务：" + (name == null ? id : name),
                text(row.get("method")) + " → " + text(row.get("target_quant")),
                text(row.get("status")), intValue(row.get("progress")),
                time(row.get("started_at")), time(row.get("updated_at")),
                "/compress/" + id, facts, null, null, null);
    }

    /** 查询训练任务，按 jobId 映射。 */
    private Map<String, GpuTaskContext> trainingContexts(long tenantId) {
        if (!trainingAvailable()) {
            return Map.of();
        }
        try {
            List<Map<String, Object>> rows = jdbc.queryForList("""
                    SELECT id, name, method, progress, status, started_at, updated_at,
                           base_model_id, dataset_id
                    FROM training.training_job
                    WHERE tenant_id=? AND status IN ('pending','queued','running','paused')
                    ORDER BY updated_at DESC
                    """, tenantId);
            Map<String, GpuTaskContext> out = new LinkedHashMap<>();
            for (Map<String, Object> row : rows) {
                String id = text(row.get("id"));
                Map<String, String> facts = new LinkedHashMap<>();
                facts.put("方法", text(row.get("method")));
                facts.put("基模", text(row.get("base_model_id")));
                facts.put("数据集", text(row.get("dataset_id")));
                out.putIfAbsent(id, new GpuTaskContext("training",
                        "训练任务：" + text(row.get("name")),
                        text(row.get("method")) + " · " + text(row.get("status")),
                        text(row.get("status")), intValue(row.get("progress")),
                        time(row.get("started_at")), time(row.get("updated_at")),
                        "/training/" + id, facts, null, null, null));
            }
            return out;
        } catch (DataAccessException ex) {  // noqa: BLE001
            trainingAvailable = false;
            log.warn("[GPU TASK CONTEXT] training query failed: {}", ex.getMessage());
            return Map.of();
        }
    }

    /** 查询推理实例，按实例 ID 映射。 */
    private Map<String, GpuTaskContext> inferenceContexts(long tenantId) {
        if (!inferenceAvailable()) {
            return Map.of();
        }
        try {
            List<Map<String, Object>> rows = jdbc.queryForList("""
                    SELECT id, name, status, engine, base_model_id, artifact_id,
                           started_at, updated_at
                    FROM serving.inference_instance
                    WHERE tenant_id=? AND status IN ('creating','loading','running')
                    ORDER BY updated_at DESC
                    """, tenantId);
            Map<String, GpuTaskContext> out = new LinkedHashMap<>();
            for (Map<String, Object> row : rows) {
                String id = text(row.get("id"));
                Map<String, String> facts = new LinkedHashMap<>();
                facts.put("引擎", text(row.get("engine")));
                facts.put("基模", text(row.get("base_model_id")));
                facts.put("制品", text(row.get("artifact_id")));
                out.putIfAbsent(id, new GpuTaskContext("inference",
                        "推理实例：" + text(row.get("name")),
                        text(row.get("engine")) + " · " + text(row.get("status")),
                        text(row.get("status")), null, time(row.get("started_at")),
                        time(row.get("updated_at")), "/inference/" + id, facts, null, null, null));
            }
            return out;
        } catch (DataAccessException ex) {  // noqa: BLE001
            inferenceAvailable = false;
            log.warn("[GPU TASK CONTEXT] inference query failed: {}", ex.getMessage());
            return Map.of();
        }
    }

    /** 翻译模型驻留上下文。 */
    private static GpuTaskContext translationContext(String modelId) {
        return new GpuTaskContext("translation", "翻译模型驻留", modelId, "residency", null,
                null, null, "/translation", Map.of("模型", modelId == null ? "—" : modelId),
                null, null, null);
    }

    /** schema/表是否存在；不存在时不报错。 */
    private boolean imagegenAvailable() {
        if (imagegenAvailable == null) {
            imagegenAvailable = tableExists("serving.imagegen_task");
        }
        return imagegenAvailable;
    }

    /** schema/表是否存在；不存在时不报错。 */
    private boolean compressAvailable() {
        if (compressAvailable == null) {
            compressAvailable = tableExists("compress.compression_job");
        }
        return compressAvailable;
    }

    /** 训练 schema/表是否存在。 */
    private boolean trainingAvailable() {
        if (trainingAvailable == null) {
            trainingAvailable = tableExists("training.training_job");
        }
        return trainingAvailable;
    }

    /** 推理 schema/表是否存在。 */
    private boolean inferenceAvailable() {
        if (inferenceAvailable == null) {
            inferenceAvailable = tableExists("serving.inference_instance");
        }
        return inferenceAvailable;
    }

    /** 已落库上下文可用性。 */
    private boolean storedAvailable() {
        if (storedAvailable == null) {
            storedAvailable = tableExists("gpu.gpu_task_context");
        }
        return storedAvailable;
    }

    /** 可空整数。 */
    private static Integer intValueOrNull(Object value) {
        return value instanceof Number number ? number.intValue() : null;
    }

    /** 可空长整数。 */
    private static Long longOrNull(Object value) {
        return value instanceof Number number ? number.longValue() : null;
    }

    /** 已落库上下文索引。 */
    private record StoredContexts(Map<String, GpuTaskContext> byTask,
                                  Map<String, GpuTaskContext> byWorker) {
    }

    /** to_regclass 检查，兼容测试库只有 gpu schema 的情况。 */
    private boolean tableExists(String name) {
        try {
            return jdbc.queryForObject("SELECT to_regclass('" + name + "')::text", String.class) != null;
        } catch (DataAccessException ex) {  // noqa: BLE001
            return false;
        }
    }

    /** 文本字段安全转换。 */
    private static String text(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    /** 整数字段安全转换。 */
    private static int intValue(Object value) {
        return value instanceof Number number ? number.intValue() : 0;
    }

    /** timestamp 字段安全转换。 */
    private static OffsetDateTime time(Object value) {
        if (value instanceof OffsetDateTime offset) {
            return offset;
        }
        if (value instanceof Timestamp timestamp) {
            return timestamp.toInstant().atOffset(OffsetDateTime.now().getOffset());
        }
        return null;
    }

    /** 截断任务摘要。 */
    private static String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        String oneLine = value.replaceAll("\\s+", " ").trim();
        return oneLine.length() <= max ? oneLine : oneLine.substring(0, max - 1) + "…";
    }
}
