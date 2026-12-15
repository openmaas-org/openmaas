package com.maas.dataset.app.handler;

import com.maas.common.runtime.ws.WsPayloads;
import com.maas.dataset.app.support.DatasetImportTransitionService;
import com.maas.dataset.domain.entity.Dataset;
import com.maas.dataset.domain.entity.DatasetImportTask;
import com.maas.dataset.domain.repository.DatasetImportTaskRepository;
import com.maas.dataset.domain.repository.DatasetRepository;
import com.maas.dataset.domain.vo.ImportEvent;
import com.maas.dataset.domain.vo.ImportStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.Map;

/** 处理 TASK_RESULT：成功回写数据集，取消/失败按规范转换（CAS + 事件）。 */
@Component
public class TaskResultHandler {

    private static final Logger log = LoggerFactory.getLogger(TaskResultHandler.class);

    private final DatasetImportTaskRepository taskRepository;
    private final DatasetRepository datasetRepository;
    private final DatasetImportTransitionService transitions;
    private final com.maas.dataset.app.service.DatasetScanService datasetScanService;
    private final com.fasterxml.jackson.databind.ObjectMapper objectMapper;

    public TaskResultHandler(DatasetImportTaskRepository taskRepository,
                             DatasetRepository datasetRepository,
                             DatasetImportTransitionService transitions,
                             com.maas.dataset.app.service.DatasetScanService datasetScanService,
                             com.fasterxml.jackson.databind.ObjectMapper objectMapper) {
        this.taskRepository = taskRepository;
        this.datasetRepository = datasetRepository;
        this.transitions = transitions;
        this.datasetScanService = datasetScanService;
        this.objectMapper = objectMapper;
    }

    /** 处理终态结果。 */
    public void handle(String taskId, WsPayloads.TaskResult payload) {
        DatasetImportTask task = WsTaskSupport.load(taskRepository, taskId);
        if (task == null) {
            log.warn("ignore TASK_RESULT for import task {}", taskId);
            return;
        }
        // 仅对「真终态」幂等忽略；PAUSED/FAILED 仍需处理（暂停中完成对账 / 取消）
        ImportStatus st = task.getStatus();
        if (st == ImportStatus.SUCCEEDED || st == ImportStatus.CANCELLED || st == ImportStatus.ABANDONED) {
            log.warn("ignore TASK_RESULT for import task {} (already {})", taskId, st);
            return;
        }
        OffsetDateTime now = OffsetDateTime.now();
        try {
            if ("cancelled".equals(payload.status())) {
                // 暂停触发的取消结果：PAUSED 时刻的 cancelled 不是真取消，忽略（保留断点）
                if (st == ImportStatus.PAUSED) {
                    log.warn("ignore pause-induced TASK_RESULT(cancelled) for import task {}", taskId);
                    return;
                }
                // 取消只应由用户主动发起（cancel() 已即时置 CANCELLED 并下发指令）。
                // 非用户取消的迟到 cancelled 视为「运行时异常停止」→ 置 FAILED（可重试），后台不产生 CANCELLED。
                transitions.transition(task.getId(), ImportEvent.FAIL,
                        Map.of("error_message", "importer stopped unexpectedly", "finished_at", now),
                        "system", null);
                log.warn("[HUB TASK RESULT] import taskId={} importer reported cancelled -> FAILED (not user cancel)",
                        taskId);
                return;
            }
            if (!"succeeded".equals(payload.status())) {
                transitions.transition(task.getId(), ImportEvent.FAIL,
                        Map.of("error_message", "importer returned status=" + payload.status(), "finished_at", now),
                        "system", null);
                return;
            }
            // 成功：暂停中完成 → 先合法 RESUME(PAUSED→PENDING)；ACK 丢失 → ACCEPT(PENDING→RUNNING)
            DatasetImportTask cur = taskRepository.findById(task.getId()).orElse(task);
            if (cur.getStatus() == ImportStatus.PAUSED) {
                cur = transitions.transition(cur.getId(), ImportEvent.RESUME, Map.of(),
                        "system", "completed while paused");
            }
            if (cur.getStatus() == ImportStatus.PENDING) {
                transitions.transition(cur.getId(), ImportEvent.ACCEPT, Map.of("started_at", now), "system", null);
            }
            Long sampleCount = payload.metrics() != null && payload.metrics().hasNonNull("sampleCount")
                    ? payload.metrics().path("sampleCount").asLong() : null;
            datasetRepository.findById(task.getDatasetId()).ifPresent(dataset ->
                    writeDataset(dataset, payload, sampleCount));
            Map<String, Object> sets = new HashMap<>();
            sets.put("output_uri", payload.outputUri());
            sets.put("progress", 100);
            sets.put("finished_at", now);
            sets.put("error_message", null);
            if (payload.sizeBytes() != null) {
                sets.put("total_bytes", payload.sizeBytes());
                sets.put("downloaded_bytes", payload.sizeBytes());
            }
            transitions.transition(task.getId(), ImportEvent.COMPLETE, sets, "system", null);
            log.info("[HUB TASK RESULT] taskId={} status=succeeded datasetId={} sizeBytes={} sampleCount={}",
                    taskId, task.getDatasetId(), payload.sizeBytes(), sampleCount);
        } catch (com.maas.common.task.lifecycle.IllegalTransitionException ex) {
            log.warn("[HUB TASK RESULT] illegal transition import task={} status={} from={} err={}",
                    taskId, payload.status(), st, ex.getMessage());
        }
    }

    private void writeDataset(Dataset dataset, WsPayloads.TaskResult payload, Long sampleCount) {
        dataset.setProvenanceJson(buildProvenance(dataset, payload));
        dataset.markImported(payload.outputUri(), payload.sizeBytes(), payload.checksum(), sampleCount);
        datasetRepository.update(dataset);
        // 导入成功后异步触发收尾扫描（受开关 maas.dataset.asset.scan.enabled 控制）
        datasetScanService.onImportSucceeded(dataset.getId(), dataset.getVersion(),
                payload.outputUri() != null ? payload.outputUri() : dataset.getStorageUri());
    }

    /** 溯源 JSON：来源/仓库/版本/地址/时间/校验和。 */
    private String buildProvenance(Dataset dataset, WsPayloads.TaskResult payload) {
        java.util.Map<String, Object> p = new java.util.LinkedHashMap<>();
        p.put("source", dataset.getOrigin());
        p.put("repoId", dataset.getSourceRepoId());
        p.put("revision", dataset.getVersion());
        p.put("url", payload.outputUri() != null ? payload.outputUri() : dataset.getStorageUri());
        p.put("downloadedAt", OffsetDateTime.now().toString());
        p.put("checksum", payload.checksum());
        try {
            return objectMapper.writeValueAsString(p);
        } catch (Exception ex) {  // noqa: BLE001
            return null;
        }
    }
}
