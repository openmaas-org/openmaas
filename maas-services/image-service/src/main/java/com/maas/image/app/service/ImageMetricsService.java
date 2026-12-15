/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.service;

import com.maas.image.app.support.DiskSpaceGuard;
import com.maas.image.domain.repository.BuildTaskRepository;
import com.maas.image.domain.repository.ImagePullTaskRepository;
import com.maas.image.domain.vo.BuildStatus;
import org.springframework.stereotype.Service;

import java.util.concurrent.atomic.AtomicLong;

/**
 * 镜像模块指标（Prometheus 文本导出，无额外依赖）。
 *
 * <p>队列深度/磁盘/构建器在线为即时 gauge；拉取/构建/扫描结果为进程内 counter。</p>
 */
@Service
public class ImageMetricsService {

    private final ImagePullTaskRepository pullTaskRepository;
    private final BuildTaskRepository buildTaskRepository;
    private final DiskSpaceGuard diskGuard;
    private final BuilderPresenceService presenceService;

    private final AtomicLong pullSucceeded = new AtomicLong();
    private final AtomicLong pullFailed = new AtomicLong();
    private final AtomicLong pullCancelled = new AtomicLong();
    private final AtomicLong buildSucceeded = new AtomicLong();
    private final AtomicLong buildFailed = new AtomicLong();
    private final AtomicLong buildCancelled = new AtomicLong();
    private final AtomicLong scanScanned = new AtomicLong();
    private final AtomicLong scanFlagged = new AtomicLong();
    private final AtomicLong scanFailed = new AtomicLong();
    private final AtomicLong buildCasConflict = new AtomicLong();
    private final AtomicLong buildTimeout = new AtomicLong();
    private final AtomicLong buildRetry = new AtomicLong();
    private final AtomicLong buildRetryExhausted = new AtomicLong();
    private final AtomicLong buildAbandoned = new AtomicLong();
    private final AtomicLong buildDependencyWaiting = new AtomicLong();
    private final AtomicLong buildDependencyReady = new AtomicLong();
    private final AtomicLong buildLateResult = new AtomicLong();

    public ImageMetricsService(ImagePullTaskRepository pullTaskRepository, BuildTaskRepository buildTaskRepository,
                               DiskSpaceGuard diskGuard, BuilderPresenceService presenceService) {
        this.pullTaskRepository = pullTaskRepository;
        this.buildTaskRepository = buildTaskRepository;
        this.diskGuard = diskGuard;
        this.presenceService = presenceService;
    }

    /** 记录拉取结果。 */
    public void pullResult(String result) {
        if ("succeeded".equals(result)) {
            pullSucceeded.incrementAndGet();
        } else if ("cancelled".equals(result)) {
            pullCancelled.incrementAndGet();
        } else {
            pullFailed.incrementAndGet();
        }
    }

    /** 记录构建结果。 */
    public void buildResult(String result) {
        if ("succeeded".equals(result)) {
            buildSucceeded.incrementAndGet();
        } else if ("cancelled".equals(result)) {
            buildCancelled.incrementAndGet();
        } else {
            buildFailed.incrementAndGet();
        }
    }

    /** 记录扫描结果。 */
    public void scanResult(String result) {
        if ("flagged".equals(result)) {
            scanFlagged.incrementAndGet();
        } else if ("scanned".equals(result)) {
            scanScanned.incrementAndGet();
        } else {
            scanFailed.incrementAndGet();
        }
    }

    /** CAS 冲突计数。 */
    public void buildCasConflict() {
        buildCasConflict.incrementAndGet();
    }

    /** 心跳/TTL 超时计数。 */
    public void buildTimeout() {
        buildTimeout.incrementAndGet();
    }

    /** 重试计数（exhausted=true 表示耗尽）。 */
    public void buildRetry(boolean exhausted) {
        if (exhausted) {
            buildRetryExhausted.incrementAndGet();
        } else {
            buildRetry.incrementAndGet();
        }
    }

    /** 放弃计数。 */
    public void buildAbandoned() {
        buildAbandoned.incrementAndGet();
    }

    /** 迟到结果对账计数（终态/不可转任务补记产物）。 */
    public void buildLateResult() {
        buildLateResult.incrementAndGet();
    }

    /** 依赖等待/就绪计数。 */
    public void buildDependency(boolean ready) {
        if (ready) {
            buildDependencyReady.incrementAndGet();
        } else {
            buildDependencyWaiting.incrementAndGet();
        }
    }

    /** 渲染 Prometheus 文本。 */
    public String render() {
        StringBuilder sb = new StringBuilder();
        sb.append("# HELP image_pull_tasks 拉取任务队列深度\n# TYPE image_pull_tasks gauge\n");
        line(sb, "image_pull_tasks", "status=\"pending\"", pullTaskRepository.countByStatus("pending"));
        line(sb, "image_pull_tasks", "status=\"running\"", pullTaskRepository.countByStatus("running"));
        sb.append("# HELP image_pull_total 拉取结果计数\n# TYPE image_pull_total counter\n");
        line(sb, "image_pull_total", "result=\"succeeded\"", pullSucceeded.get());
        line(sb, "image_pull_total", "result=\"failed\"", pullFailed.get());
        line(sb, "image_pull_total", "result=\"cancelled\"", pullCancelled.get());

        sb.append("# HELP image_build_tasks 构建任务队列深度\n# TYPE image_build_tasks gauge\n");
        line(sb, "image_build_tasks", "status=\"pending\"", buildTaskRepository.countByStatus(BuildStatus.PENDING));
        line(sb, "image_build_tasks", "status=\"running\"", buildTaskRepository.countByStatus(BuildStatus.RUNNING));
        sb.append("# HELP image_build_total 构建结果计数\n# TYPE image_build_total counter\n");
        line(sb, "image_build_total", "result=\"succeeded\"", buildSucceeded.get());
        line(sb, "image_build_total", "result=\"failed\"", buildFailed.get());
        line(sb, "image_build_total", "result=\"cancelled\"", buildCancelled.get());

        sb.append("# HELP image_scan_total 扫描结果计数\n# TYPE image_scan_total counter\n");
        line(sb, "image_scan_total", "result=\"scanned\"", scanScanned.get());
        line(sb, "image_scan_total", "result=\"flagged\"", scanFlagged.get());
        line(sb, "image_scan_total", "result=\"failed\"", scanFailed.get());

        sb.append("# HELP image_build_fsm_total 构建状态机事件计数\n# TYPE image_build_fsm_total counter\n");
        line(sb, "image_build_fsm_total", "event=\"cas_conflict\"", buildCasConflict.get());
        line(sb, "image_build_fsm_total", "event=\"timeout\"", buildTimeout.get());
        line(sb, "image_build_fsm_total", "event=\"retry\"", buildRetry.get());
        line(sb, "image_build_fsm_total", "event=\"retry_exhausted\"", buildRetryExhausted.get());
        line(sb, "image_build_fsm_total", "event=\"abandoned\"", buildAbandoned.get());
        line(sb, "image_build_fsm_total", "event=\"dependency_waiting\"", buildDependencyWaiting.get());
        line(sb, "image_build_fsm_total", "event=\"dependency_ready\"", buildDependencyReady.get());
        line(sb, "image_build_fsm_total", "event=\"late_result\"", buildLateResult.get());
        line(sb, "image_build_tasks", "status=\"abandoned\"", buildTaskRepository.countByStatus(BuildStatus.ABANDONED));

        long online = presenceService.list().stream().filter(BuilderPresenceService.Status::online).count();
        sb.append("# HELP image_builders_online 在线构建器数\n# TYPE image_builders_online gauge\n");
        sb.append("image_builders_online ").append(online).append('\n');

        DiskSpaceGuard.Usage usage = diskGuard.usage();
        if (usage != null) {
            sb.append("# HELP image_disk_free_bytes 镜像盘可用字节\n# TYPE image_disk_free_bytes gauge\n");
            sb.append("image_disk_free_bytes ").append(usage.freeBytes()).append('\n');
            sb.append("# HELP image_disk_used_percent 镜像盘已用百分比\n# TYPE image_disk_used_percent gauge\n");
            sb.append("image_disk_used_percent ").append(String.format("%.2f", usage.usedPercent())).append('\n');
        }
        return sb.toString();
    }

    private void line(StringBuilder sb, String name, String labels, long value) {
        sb.append(name).append('{').append(labels).append("} ").append(value).append('\n');
    }
}
