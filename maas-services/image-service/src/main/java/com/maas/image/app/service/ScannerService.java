/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.image.domain.repository.BaseImageRepository;
import com.maas.image.domain.repository.ImageArtifactRepository;
import com.maas.image.domain.repository.ScannerTaskRepository;
import com.maas.image.domain.repository.ImageProfileRepository;
import com.maas.image.domain.repository.ScannerResultRepository;
import com.maas.image.domain.vo.ImageComponent;
import com.maas.image.domain.vo.ScannerTask;
import com.maas.image.domain.vo.ImageProfile;
import com.maas.image.domain.vo.ScannerResult;
import com.maas.image.domain.vo.ImageSecurity;
import com.maas.image.domain.vo.ImageVulnerability;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/** 镜像内容扫描（构件/漏洞）：任务下发与结果入库（builder 执行）。 */
@Service
public class ScannerService {

    private static final Logger log = LoggerFactory.getLogger(ScannerService.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final ScannerTaskRepository taskRepository;
    private final ImageProfileRepository profileRepository;
    private final ImageArtifactRepository artifactRepository;
    private final ImageSbomIngestService sbomIngestService;
    private final BaseImageRepository baseImageRepository;
    private final ScannerResultRepository scanRepository;
    private final ImageMetricsService metrics;
    private final ImageDispositionService dispositionService;
    private final ImageIndexArchiveService indexArchiveService;
    private final String failOn;
    private final Set<String> denyLicenses;
    private final int scanTimeoutMinutes;
    private final AtomicBoolean paused = new AtomicBoolean(false);

    public ScannerService(ScannerTaskRepository taskRepository,
                                   ImageProfileRepository profileRepository,
                                   ImageArtifactRepository artifactRepository,
                                   ImageSbomIngestService sbomIngestService,
                                   BaseImageRepository baseImageRepository,
                                   ScannerResultRepository scanRepository,
                                   ImageMetricsService metrics,
                                   ImageDispositionService dispositionService,
                                   ImageIndexArchiveService indexArchiveService,
                                   @Value("${maas.image.scan.fail-on:off}") String failOn,
                                   @Value("${maas.image.scan.deny-licenses:}") String denyLicenses,
                                   @Value("${maas.image.scan.timeout-minutes:30}") int scanTimeoutMinutes) {
        this.taskRepository = taskRepository;
        this.profileRepository = profileRepository;
        this.artifactRepository = artifactRepository;
        this.sbomIngestService = sbomIngestService;
        this.baseImageRepository = baseImageRepository;
        this.scanRepository = scanRepository;
        this.metrics = metrics;
        this.dispositionService = dispositionService;
        this.indexArchiveService = indexArchiveService;
        this.scanTimeoutMinutes = scanTimeoutMinutes <= 0 ? 30 : scanTimeoutMinutes;
        this.failOn = failOn == null ? "off" : failOn.toLowerCase();
        this.denyLicenses = new HashSet<>();
        if (denyLicenses != null && !denyLicenses.isBlank()) {
            for (String s : denyLicenses.split(",")) {
                if (!s.isBlank()) {
                    this.denyLicenses.add(s.trim().toLowerCase());
                }
            }
        }
    }

    /** 创建扫描任务（默认 SBOM+漏洞）。 */
    public Long create(String subjectType, Long subjectId, String repository, String reference) {
        return create(subjectType, subjectId, repository, reference, "full");
    }

    /** 创建扫描任务（scanType：sbom=仅构件、full=SBOM+漏洞）。 */
    public Long create(String subjectType, Long subjectId, String repository, String reference, String scanType) {
        String type = scanType == null ? "full" : scanType;
        // 去重：has full 活动任务时不再重复入队 sbom（full 已含 SBOM）
        // 去重：同 subject 已有活动 full 任务 -> 直接复用，避免重复扫描与写冲突
        if ("full".equals(type) && taskRepository.existsActive(subjectType, subjectId, "full")) {
            log.info("[IMAGE SCAN] reuse active full subject={}/{}", subjectType, subjectId);
            return taskRepository.findActiveBySubject(subjectType, subjectId).map(ScannerTask::id).orElse(null);
        }
        if ("sbom".equals(type) && taskRepository.existsActive(subjectType, subjectId, "full")) {
            log.info("[IMAGE SCAN] skip sbom (full active) subject={}/{}", subjectType, subjectId);
            return taskRepository.findActiveBySubject(subjectType, subjectId).map(ScannerTask::id).orElse(null);
        }
        taskRepository.save(new ScannerTask(null, 0L, subjectType, subjectId, repository, reference,
                type, "pending", null, null, null, null, null));
        if ("base".equals(subjectType)) {
            baseImageRepository.updateContentScan(subjectId, "pending", null);
        }
        return taskRepository.nextPending().map(ScannerTask::id).orElse(null);
    }

    /** 取消任务（pending/running）。 */
    public void cancel(Long taskId) {
        taskRepository.findById(taskId).ifPresent(t -> {
            if ("pending".equals(t.status()) || "running".equals(t.status())) {
                taskRepository.updateStatus(taskId, "cancelled", "用户取消");
                if ("base".equals(t.subjectType())) {
                    baseImageRepository.updateContentScan(t.subjectId(), "cancelled", OffsetDateTime.now());
                }
            }
        });
    }

    /** 重排任务（failed/cancelled → pending）。 */
    public void retry(Long taskId) {
        taskRepository.findById(taskId).ifPresent(t -> {
            if ("failed".equals(t.status()) || "cancelled".equals(t.status())) {
                taskRepository.resetPending(taskId);
            }
        });
    }

    /** 全局暂停/恢复扫描派发。 */
    public void setPaused(boolean value) {
        paused.set(value);
    }

    /** 是否暂停。 */
    public boolean isPaused() {
        return paused.get();
    }

    /** 任务是否已被取消（供 builder 轮询终止）。 */
    public boolean isCancelled(Long taskId) {
        return taskRepository.findById(taskId).map(t -> "cancelled".equals(t.status())).orElse(true);
    }

    /** 队列视图（按状态，最多 limit）。 */
    public List<ScannerTask> jobs(String status, int limit) {
        return taskRepository.listByStatus(status, limit);
    }

    /** 主体当前活动任务 ID（无则 null）。 */
    public Long activeTaskId(String subjectType, Long subjectId) {
        return taskRepository.findActiveBySubject(subjectType, subjectId).map(ScannerTask::id).orElse(null);
    }

    /** 回收僵尸任务：running 超阈值置 failed。 */
    @org.springframework.scheduling.annotation.Scheduled(fixedDelayString = "${maas.image.scan.reconcile-ms:60000}")
    public void reconcileStale() {
        int timeoutMin = scanTimeoutMinutes;
        int n = taskRepository.failStale(OffsetDateTime.now().minusMinutes(timeoutMin));
        if (n > 0) {
            log.warn("[IMAGE SCAN] reconciled {} stale running task(s) (>{} min) -> failed", n, timeoutMin);
            metrics.scanResult("timeout");
        }
    }

    /** 拉取待执行任务（标记执行中）；不具备工具的节点不领取需要该工具的任务。 */
    public Optional<ScannerTask> next(String nodeId, String tools) {
        if (paused.get()) {
            return Optional.empty();
        }
        Optional<ScannerTask> task = taskRepository.nextPending();
        if (task.isEmpty()) {
            return task;
        }
        ScannerTask t = task.get();
        boolean capable = "sbom".equals(t.scanType())
                ? (hasTool(tools, "syft") || hasTool(tools, "trivy"))
                : hasTool(tools, "trivy");
        if (!capable) {
            return Optional.empty();
        }
        taskRepository.markRunning(t.id(), nodeId);
        if ("base".equals(t.subjectType())) {
            baseImageRepository.updateContentScan(t.subjectId(), "running", null);
        }
        return task;
    }

    /** 工具是否具备（逗号分隔）。 */
    private boolean hasTool(String tools, String name) {
        if (tools == null || tools.isBlank()) {
            return false;
        }
        for (String s : tools.split(",")) {
            if (name.equalsIgnoreCase(s.trim())) {
                return true;
            }
        }
        return false;
    }

    /**
     * 结果入库。
     *
     * @param taskId         任务 ID
     * @param componentsJson SBOM（CycloneDX）
     * @param scanJson       漏洞（Trivy JSON）
     * @param status         succeeded/failed
     * @param error          错误
     */
    public void submit(Long taskId, String componentsJson, String scanJson, String status, String error) {
        ScannerTask task = taskRepository.findById(taskId)
                .orElseThrow(() -> new BizException(ErrorCode.SCAN_TASK_NOT_FOUND, "扫描任务不存在: " + taskId));
        if ("succeeded".equals(status)) {
            List<ImageComponent> components = sbomIngestService.ingest(task.subjectType(), task.subjectId(), componentsJson);
            // 仅安全扫描（含漏洞 JSON）更新策略与漏洞；纯 SBOM 任务不覆盖既有安全结果
            boolean security = scanJson != null;
            String scanStatus = security
                    ? dispositionService.apply(task.subjectType(), task.subjectId(), scanJson, components).scanStatus()
                    : null;
            if (security) {
                Optional<ImageProfile> profileOpt = profileRepository.findBySubject(task.subjectType(), task.subjectId());
                if (profileOpt.isPresent()) {
                    ImageProfile p = profileOpt.get();
                    ImageProfile updated = new ImageProfile(p.id(), p.tenantId(), p.subjectType(), p.subjectId(),
                            p.repository(), p.digest(), p.mediaType(), p.os(), p.architecture(), p.variant(),
                            p.sizeBytes(), p.layerCount(), p.configJson(), p.sourceRef(), p.localRef(),
                            scanStatus, "trivy", null, p.publishedAt(), OffsetDateTime.now(), p.platformDigests());
                    profileRepository.update(updated);
                }
                if ("artifact".equals(task.subjectType())) {
                    artifactRepository.updateSecurity(task.subjectId(), componentsJson, scanJson);
                    // M2-b：归档产物索引 images/{role}/{tag}/（失败不阻断）
                    try {
                        indexArchiveService.archive(task.subjectId());
                    } catch (Exception ex) {  // noqa: BLE001
                        log.warn("[IMAGE INDEX] archive failed artifact={}: {}", task.subjectId(), ex.getMessage());
                    }
                }
            }
            scanRepository.upsert(new ScannerResult(null, task.tenantId(), task.subjectType(), task.subjectId(),
                    "trivy", null, componentsJson, scanJson, scanStatus, OffsetDateTime.now(), null, null));
            if ("base".equals(task.subjectType())) {
                baseImageRepository.updateComponentCount(task.subjectId(), components.size());
                baseImageRepository.updateVulnStats(task.subjectId(), countVulns(scanJson), scanStatus);
                baseImageRepository.updateContentScan(task.subjectId(), "succeeded", OffsetDateTime.now());
            }
            metrics.scanResult(security ? scanStatus : "sbom");
            log.info("[AUDIT] image.scan task={} type={} subject={}/{} components={} status={}", taskId,
                    task.scanType(), task.subjectType(), task.subjectId(), components.size(),
                    security ? scanStatus : "sbom");
        } else {
            metrics.scanResult("failed");
            if ("base".equals(task.subjectType())) {
                baseImageRepository.updateContentScan(task.subjectId(),
                        "cancelled".equals(status) ? "cancelled" : "failed", OffsetDateTime.now());
            }
            log.warn("[IMAGE CONTENT SCAN] task={} failed: {}", taskId, error);
        }
        taskRepository.markFinished(taskId, status, error);
    }

    /** 评估扫描策略：严重级阈值 + 许可证拒绝列表 → scanned/flagged。 */
    private String evaluatePolicy(List<ImageComponent> components, String scanJson) {
        if (!denyLicenses.isEmpty()) {
            for (ImageComponent c : components) {
                if (c.license() != null && denyLicenses.contains(c.license().toLowerCase())) {
                    return "flagged";
                }
            }
        }
        int threshold = severityRank(failOn);
        if (threshold >= 0 && scanJson != null) {
            try {
                for (JsonNode r : MAPPER.readTree(scanJson).path("Results")) {
                    for (JsonNode v : r.path("Vulnerabilities")) {
                        int rank = severityRank(v.path("Severity").asText(""));
                        if (rank >= 0 && rank <= threshold) {
                            return "flagged";
                        }
                    }
                }
            } catch (Exception ignored) {
                // 解析失败不影响
            }
        }
        return "scanned";
    }

    /** 严重级排序（critical=0..low=3；off/未知=-1）。 */
    private int severityRank(String s) {
        if (s == null) {
            return -1;
        }
        return switch (s.toLowerCase()) {
            case "critical" -> 0;
            case "high" -> 1;
            case "medium" -> 2;
            case "low" -> 3;
            default -> -1;
        };
    }

    /** 统计 Trivy 漏洞数。 */
    private int countVulns(String scanJson) {
        int n = 0;
        if (scanJson == null || scanJson.isBlank()) {
            return 0;
        }
        try {
            for (JsonNode r : MAPPER.readTree(scanJson).path("Results")) {
                n += r.path("Vulnerabilities").size();
            }
        } catch (Exception ignored) {  // noqa: BLE001
            // 解析失败按 0
        }
        return n;
    }

    /** 安全扫描策略结果（scanned/flagged；无则 null）。 */
    public String scanStatus(String subjectType, Long subjectId) {
        return scanRepository.findBySubject(subjectType, subjectId).map(ScannerResult::status).orElse(null);
    }

    /** 查询主体最新安全扫描结果（漏洞明细解析自 Trivy JSON）。 */
    public ImageSecurity security(String subjectType, Long subjectId) {
        ScannerResult scan = scanRepository.findBySubject(subjectType, subjectId).orElse(null);
        if (scan == null) {
            return new ImageSecurity(null, null, List.of());
        }
        return new ImageSecurity(scan.status(), scan.scannedAt(), parseVulns(scan.scanJson()));
    }

    /** 解析 Trivy JSON 漏洞明细。 */
    private List<ImageVulnerability> parseVulns(String scanJson) {
        List<ImageVulnerability> out = new ArrayList<>();
        if (scanJson == null || scanJson.isBlank()) {
            return out;
        }
        try {
            for (JsonNode r : MAPPER.readTree(scanJson).path("Results")) {
                for (JsonNode v : r.path("Vulnerabilities")) {
                    out.add(new ImageVulnerability(v.path("VulnerabilityID").asText(""),
                            v.path("PkgName").asText(""), v.path("InstalledVersion").asText(""),
                            v.path("FixedVersion").asText(""), v.path("Severity").asText(""),
                            v.path("Title").asText("")));
                }
            }
        } catch (Exception ignored) {
            // 解析失败返回已收集部分
        }
        return out;
    }
}
