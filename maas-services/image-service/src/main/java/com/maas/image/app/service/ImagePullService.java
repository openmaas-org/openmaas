/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.image.app.support.DiskSpaceGuard;
import com.maas.image.app.support.InstanceInfo;
import com.maas.image.app.support.SignatureVerifier;
import com.maas.image.app.support.WebhookNotifier;
import com.maas.image.app.service.ImageMetricsService;
import com.maas.image.domain.repository.BaseImageRepository;
import com.maas.image.domain.repository.ImagePullLogRepository;
import com.maas.image.domain.repository.ImagePullTaskRepository;
import com.maas.image.domain.vo.ImagePullLog;
import com.maas.image.domain.vo.BaseImage;
import com.maas.image.domain.vo.ImageProfile;
import com.maas.image.domain.vo.ImagePullTask;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 基础镜像异步拉取：任务队列 + 有界并发 + 平台过滤 + 进度 + 重试退避 + 取消。
 */
@Service
public class ImagePullService {

    private static final Logger log = LoggerFactory.getLogger(ImagePullService.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final BaseImageRepository baseImageRepository;
    private final ImagePullTaskRepository taskRepository;
    private final ImageMirrorService mirrorService;
    private final ImageInspectionService inspectionService;
    private final ScannerService contentScanService;
    private final DiskSpaceGuard diskGuard;
    private final SignatureVerifier signatureVerifier;
    private final WebhookNotifier notifier;
    private final ImageMetricsService metrics;
    private final ImagePullLogRepository logRepository;
    private final InstanceInfo instanceInfo;
    private final ExecutorService executor;
    private final int concurrency;
    private final int maxAttempts;
    private final long backoffBaseSeconds;
    private final long backoffMaxSeconds;
    private final AtomicInteger running = new AtomicInteger();
    private final Set<Long> cancelFlags = ConcurrentHashMap.newKeySet();
    private final Set<Long> pauseFlags = ConcurrentHashMap.newKeySet();

    public ImagePullService(BaseImageRepository baseImageRepository, ImagePullTaskRepository taskRepository,
                            ImageMirrorService mirrorService, ImageInspectionService inspectionService,
                            ScannerService contentScanService, DiskSpaceGuard diskGuard,
                            SignatureVerifier signatureVerifier, WebhookNotifier notifier, ImageMetricsService metrics,
                            ImagePullLogRepository logRepository, InstanceInfo instanceInfo,
                            @Value("${maas.image.pull.concurrency:2}") int concurrency,
                            @Value("${maas.image.pull.max-attempts:2}") int maxAttempts,
                            @Value("${maas.image.pull.backoff-base-seconds:10}") long backoffBaseSeconds,
                            @Value("${maas.image.pull.backoff-max-seconds:120}") long backoffMaxSeconds) {
        this.baseImageRepository = baseImageRepository;
        this.taskRepository = taskRepository;
        this.mirrorService = mirrorService;
        this.inspectionService = inspectionService;
        this.contentScanService = contentScanService;
        this.diskGuard = diskGuard;
        this.signatureVerifier = signatureVerifier;
        this.notifier = notifier;
        this.metrics = metrics;
        this.logRepository = logRepository;
        this.instanceInfo = instanceInfo;
        this.concurrency = Math.max(1, concurrency);
        this.maxAttempts = Math.max(1, maxAttempts);
        this.backoffBaseSeconds = Math.max(1, backoffBaseSeconds);
        this.backoffMaxSeconds = Math.max(this.backoffBaseSeconds, backoffMaxSeconds);
        this.executor = Executors.newFixedThreadPool(this.concurrency, r -> {
            Thread t = new Thread(r, "image-pull");
            t.setDaemon(true);
            return t;
        });
    }

    /** 单个拉取。 */
    public Long pull(Long baseImageId) {
        return pull(baseImageId, false);
    }

    /**
     * 拉取（force=false 且摘要无变化时跳过）。
     *
     * @param baseImageId 基础镜像
     * @param force       强制重拉
     * @return 任务 ID；跳过时返回 -1
     */
    public Long pull(Long baseImageId, boolean force) {
        if (!force) {
            BaseImage image = baseImageRepository.findById(baseImageId).orElse(null);
            if (image != null && image.sourceRef() != null) {
                // 与上游摘要比较（locked_digest 为上游；digest 现为本地摘要）
                String currentUpstream = image.lockedDigest() != null ? image.lockedDigest() : image.digest();
                if (currentUpstream != null && "mirrored".equals(image.pullStatus())) {
                    try {
                        String upstream = mirrorService.resolveDigest(image.sourceRef());
                        if (currentUpstream.equals(upstream)) {
                            log.info("[IMAGE PULL] base={} digest unchanged, skip (force=false)", baseImageId);
                            return -1L;
                        }
                    } catch (Exception ignored) {  // noqa: BLE001
                        // 解析失败则照常拉取
                    }
                } else {
                    // 暂停任务优先复用（保留已完成层与尝试次数）
                    java.util.Optional<ImagePullTask> pausedTask =
                            taskRepository.findLatestPausedByBaseImage(baseImageId);
                    if (pausedTask.isPresent()) {
                        Long taskId = pausedTask.get().id();
                        retry(taskId);
                        log.info("[IMAGE PULL] base={} resumed paused task {}", baseImageId, taskId);
                        return taskId;
                    }
                }
            }
        }
        return enqueue(baseImageId, null);
    }

    /** 拉取预览：上游摘要 vs 当前摘要（是否变化）。 */
    public PullPreview preview(Long baseImageId) {
        BaseImage image = baseImageRepository.findById(baseImageId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "基础镜像不存在: " + baseImageId));
        String upstream = null;
        String note = null;
        try {
            upstream = mirrorService.resolveDigest(image.sourceRef());
        } catch (Exception ex) {  // noqa: BLE001
            note = ex.getMessage();
        }
        // 仅当本地确实可用（mirrored 且 localAvailable）时才判定“摘要未变化”，避免未拉取目录项误报
        String currentUpstream = image.lockedDigest() != null ? image.lockedDigest() : image.digest();
        boolean same = image.localAvailable() && "mirrored".equals(image.pullStatus())
                && upstream != null && currentUpstream != null && currentUpstream.equals(upstream);
        String pullStatus = image.pullStatus();
        boolean resumable = ("paused".equals(pullStatus)
                || "cancelled".equals(pullStatus)
                || "failed".equals(pullStatus))
                || taskRepository.findLatestPausedByBaseImage(baseImageId).isPresent();
        return new PullPreview(upstream, image.digest(), same, note, pullStatus, resumable, image.localAvailable());
    }

    /** 暂停拉取（保存已完成的层；恢复用 retry）。 */
    public void pause(Long baseImageId) {
        pauseFlags.add(baseImageId);
        cancelFlags.add(baseImageId);
        taskRepository.findActiveByBaseImage(baseImageId).ifPresent(t -> taskRepository.markPaused(t.id()));
        baseImageRepository.updatePullState(baseImageId, null, null, null, null, "paused", "registered", 0L, 0L,
                null, null);
    }

    /** 批量拉取。 */
    public String pullBatch(List<Long> baseImageIds) {
        return pullBatch(baseImageIds, false);
    }

    /** 批量拉取（force 透传；force=false 时跳过摘要未变化项）。 */
    public String pullBatch(List<Long> baseImageIds, boolean force) {
        String batchId = UUID.randomUUID().toString();
        for (Long id : baseImageIds) {
            boolean skip = false;
            if (!force) {
                BaseImage img = baseImageRepository.findById(id).orElse(null);
                String imgUpstream = img == null ? null
                        : (img.lockedDigest() != null ? img.lockedDigest() : img.digest());
                if (img != null && img.sourceRef() != null && imgUpstream != null
                        && "mirrored".equals(img.pullStatus())) {
                    try {
                        skip = imgUpstream.equals(mirrorService.resolveDigest(img.sourceRef()));
                    } catch (Exception ignored) {  // noqa: BLE001
                        skip = false;
                    }
                }
            }
            if (!skip) {
                enqueue(id, batchId);
            }
        }
        return batchId;
    }

    /** 批量暂停。 */
    public int pauseBatch(List<Long> baseImageIds) {
        int n = 0;
        for (Long id : baseImageIds) {
            pause(id);
            n++;
        }
        return n;
    }

    /** 取消某基础镜像的进行中任务。 */
    public void cancel(Long baseImageId) {
        pauseFlags.remove(baseImageId);
        cancelFlags.add(baseImageId);
        taskRepository.findActiveByBaseImage(baseImageId).ifPresent(t -> taskRepository.markCancelled(t.id()));
        baseImageRepository.updatePullState(baseImageId, null, null, null, null, "cancelled", "registered", 0L, 0L,
                null, null);
    }

    /** 清理已结束任务。 */
    public int cleanupFinished(boolean hard) {
        try {
            logRepository.deleteOlderThan(OffsetDateTime.now().minusDays(7));
        } catch (Exception ignored) {  // noqa: BLE001
            // TTL 清理失败忽略
        }
        return hard ? taskRepository.deleteFinishedPhysical() : taskRepository.deleteFinished();
    }

    /** 批量重试（按任务 id）。 */
    public int retryTasks(List<Long> taskIds) {
        int n = 0;
        for (Long id : taskIds) {
            try {
                retry(id);
                n++;
            } catch (Exception ignored) {  // noqa: BLE001
                // 忽略非法状态
            }
        }
        return n;
    }

    /** 批量暂停（按任务 id）。 */
    public int pauseTasks(List<Long> taskIds) {
        int n = 0;
        for (Long id : taskIds) {
            java.util.Optional<ImagePullTask> task = taskRepository.findById(id);
            if (task.isPresent() && ("pending".equals(task.get().status()) || "running".equals(task.get().status()))) {
                pause(task.get().baseImageId());
                n++;
            }
        }
        return n;
    }

    /** 批量取消（按任务 id）。 */
    public int cancelTasks(List<Long> taskIds) {
        int n = 0;
        for (Long id : taskIds) {
            java.util.Optional<ImagePullTask> task = taskRepository.findById(id);
            if (task.isPresent() && ("pending".equals(task.get().status()) || "running".equals(task.get().status()))) {
                cancel(task.get().baseImageId());
                n++;
            }
        }
        return n;
    }

    /** 清理任务（ids 为空=全部已结束；hard=物理删除并清理日志）。 */
    public int cleanupTasks(List<Long> ids, boolean hard) {
        if (ids == null || ids.isEmpty()) {
            return cleanupFinished(hard);
        }
        int n;
        if (hard) {
            java.util.Set<Long> baseIds = new java.util.HashSet<>();
            for (Long id : ids) {
                taskRepository.findById(id).ifPresent(task -> baseIds.add(task.baseImageId()));
            }
            n = taskRepository.deleteByIdsPhysical(ids);
            for (Long baseId : baseIds) {
                try {
                    logRepository.deleteByBaseImage(baseId);
                } catch (Exception ignored) {  // noqa: BLE001
                    // 日志清理失败忽略
                }
            }
        } else {
            n = taskRepository.deleteFinishedByIds(ids);
        }
        return n;
    }

    /** 任务列表（队列可视化）。 */
    public List<ImagePullTask> list(String status, String batchId, int limit) {
        return taskRepository.list(status, batchId, limit);
    }

    /** 批量查询任务执行器。 */
    public java.util.Map<Long, String[]> executorByIds(java.util.Collection<Long> taskIds) {
        return taskRepository.executorByIds(taskIds);
    }

    /** 查询拉取日志（增量）。 */
    public java.util.List<ImagePullLog> listLogs(Long baseImageId, Long afterId, int limit) {
        return logRepository.list(baseImageId, afterId, limit);
    }

    /** 写拉取日志（尽力而为，不影响主流程）。 */
    private void appendLog(Long baseImageId, Long taskId, int attempt, String level, String message) {
        try {
            logRepository.append(baseImageId, taskId, attempt, level, message, instanceInfo.id());
        } catch (Exception ignored) {  // noqa: BLE001
            // 日志失败不影响拉取
        }
    }

    private static String levelFor(String status) {
        return "failed".equals(status) ? "ERROR" : "WARN";
    }

    /** 重试失败/取消的任务。 */
    public void retry(Long taskId) {
        ImagePullTask task = taskRepository.findById(taskId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "任务不存在: " + taskId));
        if (!"failed".equals(task.status()) && !"cancelled".equals(task.status())
                && !"paused".equals(task.status())) {
            throw new BizException(ErrorCode.COMPRESS_PLAN_STATE, "仅失败/取消/暂停任务可重试");
        }
        cancelFlags.remove(task.baseImageId());
        pauseFlags.remove(task.baseImageId());
        taskRepository.markRetry(taskId, null, null);
        baseImageRepository.updatePullState(task.baseImageId(), null, null, null, null, "queued", "registered", 0L, 0L,
                null, null);
    }

    /** 启动自愈：将遗留 running 任务标记失败（worker 重启导致）。 */
    @EventListener(ApplicationReadyEvent.class)
    public void recoverStaleRunning() {
        java.util.List<ImagePullTask> stale = taskRepository.list("running", null, 1000);
        int n = taskRepository.requeueStaleRunning(0);
        for (ImagePullTask t : stale) {
            baseImageRepository.updatePullState(t.baseImageId(), null, null, null, null,
                    "queued", "registered", 0L, 0L, null, null);
        }
        if (n > 0) {
            log.warn("[IMAGE PULL] recovered {} stale running task(s)", n);
        }
    }

    /** 周期自愈：回收超时 running 任务（worker 异常退出）。 */
    @Scheduled(fixedDelayString = "${maas.image.pull.stale-check-ms:300000}")
    public void recoverStaleRunningPeriodic() {
        int n = taskRepository.requeueStaleRunning(30);
        if (n > 0) {
            log.info("[IMAGE PULL] requeued {} stale running task(s) to resume from part", n);
        }
    }

    /** 调度：按并发额度派发待执行任务。 */
    @Scheduled(fixedDelayString = "${maas.image.pull.poll-ms:2000}")
    public void dispatch() {
        while (running.get() < concurrency) {
            Optional<ImagePullTask> next = taskRepository.nextPending();
            if (next.isEmpty()) {
                return;
            }
            ImagePullTask task = next.get();
            taskRepository.markRunning(task.id());
            running.incrementAndGet();
            executor.submit(() -> {
                try {
                    execute(task);
                } finally {
                    running.decrementAndGet();
                }
            });
        }
    }

    private Long enqueue(Long baseImageId, String batchId) {
        BaseImage image = baseImageRepository.findById(baseImageId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "基础镜像不存在: " + baseImageId));
        taskRepository.save(new ImagePullTask(null, 0L, baseImageId, batchId, "pending",
                0, 0, null, 0, maxAttempts, null, null, null, null));
        pauseFlags.remove(image.id());
        cancelFlags.remove(image.id());
        baseImageRepository.updatePullState(image.id(), null, null, null, null, "queued", "registered", 0L, 0L,
                null, null);
        Long taskId = taskRepository.nextPending().map(ImagePullTask::id).orElse(null);
        if (taskId != null) {
            taskRepository.setExecutor(taskId, instanceInfo.id(), instanceInfo.host());
        }
        appendLog(image.id(), taskId, 0, "INFO", "已加入拉取队列 source=" + image.sourceRef());
        return taskId;
    }

    private java.util.List<String> parsePlatforms(String csv) {
        java.util.List<String> list = new java.util.ArrayList<>();
        if (csv != null && !csv.isBlank()) {
            for (String p : csv.split(",")) {
                if (!p.isBlank()) {
                    list.add(p.trim());
                }
            }
        }
        return list;
    }

    private void execute(ImagePullTask task) {
        BaseImage image = baseImageRepository.findById(task.baseImageId()).orElse(null);
        if (image == null) {
            taskRepository.markFinished(task.id(), "failed", "基础镜像不存在");
            return;
        }
        long baseId = image.id();
        int attemptNo = task.attempts() + 1;
        baseImageRepository.updatePullState(baseId, null, null, null, null, "pulling", "registered", 0L, 0L,
                null, null);
        appendLog(baseId, task.id(), attemptNo, "INFO", "开始拉取 source=" + image.sourceRef()
                + " attempt=" + attemptNo + "/" + task.maxAttempts());
        appendLog(baseId, task.id(), attemptNo, "INFO",
                "拉取服务(管理面): " + instanceInfo.id() + " @" + instanceInfo.host());
        long[] total = {0};
        long[] done = {0};
        long[] lastPersist = {0};
        try {
            signatureVerifier.verifySource(image.sourceRef());
            java.util.List<String> override = parsePlatforms(image.platform());
            ImageMirrorService.MirrorResult result = mirrorService.mirror(image.sourceRef(), image.repository(),
                    image.tag(), new ImageMirrorService.PullProgress() {
                        public void onTotal(long totalBytes) {
                            total[0] = totalBytes;
                            diskGuard.require(totalBytes);
                            baseImageRepository.updatePullState(baseId, null, null, null, null, "pulling",
                                    "registered", 0L, totalBytes, null, null);
                            taskRepository.updateProgress(task.id(), 0, totalBytes);
                        }

                        public void onLog(String level, String message) {
                            appendLog(baseId, task.id(), attemptNo, level, message);
                        }

                        public void onProgress(long doneBytes) {
                            if (cancelFlags.contains(baseId)) {
                                throw new BizException(ErrorCode.INVALID_PARAM, "拉取已取消");
                            }
                            done[0] = doneBytes;
                            long now = System.currentTimeMillis();
                            if (now - lastPersist[0] >= 1500) {
                                lastPersist[0] = now;
                                taskRepository.updateProgress(task.id(), doneBytes, total[0]);
                                baseImageRepository.updatePullState(baseId, null, null, null, null, "pulling",
                                        "registered", doneBytes, total[0], null, null);
                            }
                        }
                    }, override.isEmpty() ? null : override);
            ImageProfile profile = null;
            try {
                profile = inspectionService.inspect("base", baseId, 0L, result.targetRepository(), result.digest(),
                        image.sourceRef(), result.localRef());
            } catch (Exception ex) {  // noqa: BLE001
                log.warn("[IMAGE PULL] inspect after pull failed base={}: {}", baseId, ex.getMessage());
            }
            String platformsJson = MAPPER.writeValueAsString(result.platforms());
            baseImageRepository.updatePullState(baseId, result.digest(), result.localRef(),
                    total[0] > 0 ? total[0] : null, platformsJson, "mirrored", "mirrored", total[0], total[0],
                    profile != null ? profile.publishedAt() : null, true);
            taskRepository.markFinished(task.id(), "succeeded", null);
            appendLog(baseId, task.id(), attemptNo, "INFO", "拉取成功 " + result.localRef() + " digest=" + result.digest());
            log.info("[AUDIT] image.pull base={} ref={} -> {} ({})", baseId, image.sourceRef(),
                    result.localRef(), result.digest());
            metrics.pullResult("succeeded");
            notifier.notify("image.pull", java.util.Map.of("baseImageId", baseId, "status", "succeeded",
                    "localRef", result.localRef(), "digest", result.digest()));
            // 自动内容扫描（P7.2）
            try {
                contentScanService.create("base", baseId, result.targetRepository(), result.digest());
            } catch (Exception ex) {  // noqa: BLE001
                log.warn("[IMAGE PULL] auto content-scan enqueue failed base={}: {}", baseId, ex.getMessage());
            }
        } catch (Exception ex) {  // noqa: BLE001
            boolean paused = pauseFlags.contains(baseId);
            boolean cancelled = ex.getMessage() != null && ex.getMessage().contains("取消");
            int effectiveAttempt = task.attempts() + 1;
            if (!cancelled && effectiveAttempt < task.maxAttempts()) {
                long delay = Math.min(backoffMaxSeconds, backoffBaseSeconds * (1L << Math.min(effectiveAttempt, 6)));
                taskRepository.markRetry(task.id(), OffsetDateTime.now().plusSeconds(delay), ex.getMessage());
                baseImageRepository.updatePullState(baseId, null, null, null, null, "queued", "registered", 0L, 0L,
                        null, null);
                appendLog(baseId, task.id(), attemptNo, "WARN", "尝试 " + effectiveAttempt + " 失败，"
                        + delay + "s 后重试: " + ex.getMessage());
                log.warn("[IMAGE PULL] base={} attempt {}/{} failed, retry in {}s: {}", baseId, effectiveAttempt,
                        task.maxAttempts(), delay, ex.getMessage());
            } else {
                String status = paused ? "paused" : (cancelled ? "cancelled" : "failed");
                baseImageRepository.updatePullState(baseId, null, null, null, null,
                        status, "registered", done[0], total[0], null, false);
                taskRepository.markFinished(task.id(), status, ex.getMessage());
                appendLog(baseId, task.id(), attemptNo, levelFor(status),
                        status + ": " + ex.getMessage());
                log.warn("[IMAGE PULL] base={} {}: {}", baseId, status, ex.getMessage());
                metrics.pullResult(status);
                notifier.notify("image.pull", java.util.Map.of("baseImageId", baseId,
                        "status", status, "error", String.valueOf(ex.getMessage())));
            }
        } finally {
            cancelFlags.remove(baseId);
            pauseFlags.remove(baseId);
            try {
                logRepository.trimToCap(baseId, 5000);
            } catch (Exception ignored) {  // noqa: BLE001
                // 清理失败忽略
            }
        }
    }

    /**
     * 拉取预览。
     *
     * @param upstreamDigest 上游摘要
     * @param currentDigest  当前摘要
     * @param same           是否一致
     * @param note           解析失败说明
     * @param pullStatus     当前拉取状态
     * @param resumable      是否可恢复（暂停/取消/失败）
     * @param localAvailable 本地是否可用
     */
    public record PullPreview(String upstreamDigest, String currentDigest, boolean same, String note,
                              String pullStatus, boolean resumable, boolean localAvailable) {
    }
}
