/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.maas.image.domain.repository.ImagePullTaskRepository;
import com.maas.image.domain.vo.ImagePullTask;
import com.maas.image.infrastructure.persistence.mapper.ImagePullTaskMapper;
import com.maas.image.infrastructure.persistence.po.ImagePullTaskPO;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

/** 基础镜像拉取任务仓储实现。 */
@Repository
public class ImagePullTaskRepositoryImpl implements ImagePullTaskRepository {

    private final ImagePullTaskMapper mapper;

    public ImagePullTaskRepositoryImpl(ImagePullTaskMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public void save(ImagePullTask task) {
        ImagePullTaskPO po = new ImagePullTaskPO();
        po.setTenantId(task.tenantId());
        po.setBaseImageId(task.baseImageId());
        po.setBatchId(task.batchId());
        po.setStatus(task.status());
        po.setTotalBytes(0L);
        po.setDoneBytes(0L);
        po.setAttempts(0);
        po.setMaxAttempts(task.maxAttempts() > 0 ? task.maxAttempts() : 2);
        po.setCreatedAt(OffsetDateTime.now());
        mapper.insert(po);
    }

    @Override
    public Optional<ImagePullTask> findById(Long id) {
        return Optional.ofNullable(mapper.selectById(id)).map(this::toView);
    }

    @Override
    public Optional<ImagePullTask> nextPending() {
        QueryWrapper<ImagePullTaskPO> q = new QueryWrapper<>();
        q.eq("status", "pending")
                .and(w -> w.isNull("retry_after").or().le("retry_after", OffsetDateTime.now()))
                .orderByAsc("id").last("limit 1");
        return mapper.selectList(q).stream().findFirst().map(this::toView);
    }

    @Override
    public void markRunning(Long id) {
        mapper.update(null, new UpdateWrapper<ImagePullTaskPO>().eq("id", id)
                .set("status", "running").set("started_at", OffsetDateTime.now())
                .setSql("attempts = attempts + 1"));
    }

    @Override
    public void updateProgress(Long id, long doneBytes, long totalBytes) {
        mapper.update(null, new UpdateWrapper<ImagePullTaskPO>().eq("id", id)
                .set("done_bytes", doneBytes).set("total_bytes", totalBytes));
    }

    @Override
    public void markFinished(Long id, String status, String errorMessage) {
        mapper.update(null, new UpdateWrapper<ImagePullTaskPO>().eq("id", id)
                .set("status", status).set("error_message", errorMessage)
                .set("finished_at", OffsetDateTime.now()));
    }

    @Override
    public void markRetry(Long id, OffsetDateTime retryAfter, String errorMessage) {
        mapper.update(null, new UpdateWrapper<ImagePullTaskPO>().eq("id", id)
                .set("status", "pending").set("retry_after", retryAfter)
                .set("error_message", errorMessage));
    }

    @Override
    public void markCancelled(Long id) {
        mapper.update(null, new UpdateWrapper<ImagePullTaskPO>().eq("id", id)
                .in("status", "pending", "running").set("status", "cancelled")
                .set("finished_at", OffsetDateTime.now()));
    }

    @Override
    public void markPaused(Long id) {
        mapper.update(null, new UpdateWrapper<ImagePullTaskPO>().eq("id", id)
                .in("status", "pending", "running").set("status", "paused")
                .set("finished_at", OffsetDateTime.now()));
    }

    @Override
    public Optional<ImagePullTask> findActiveByBaseImage(Long baseImageId) {
        QueryWrapper<ImagePullTaskPO> q = new QueryWrapper<>();
        q.eq("base_image_id", baseImageId).in("status", "pending", "running")
                .orderByDesc("id").last("limit 1");
        return mapper.selectList(q).stream().findFirst().map(this::toView);
    }

    @Override
    public void setExecutor(Long id, String executorId, String executorHost) {
        mapper.update(null, new UpdateWrapper<ImagePullTaskPO>().eq("id", id)
                .set("executor_id", executorId).set("executor_host", executorHost));
    }

    @Override
    public java.util.Map<Long, String[]> executorByIds(java.util.Collection<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return java.util.Map.of();
        }
        java.util.Map<Long, String[]> map = new java.util.HashMap<>();
        for (ImagePullTaskPO po : mapper.selectList(new QueryWrapper<ImagePullTaskPO>()
                .select("id", "executor_id", "executor_host").in("id", ids))) {
            map.put(po.getId(), new String[]{po.getExecutorId(), po.getExecutorHost()});
        }
        return map;
    }

    @Override
    public Optional<ImagePullTask> findLatestPausedByBaseImage(Long baseImageId) {
        QueryWrapper<ImagePullTaskPO> q = new QueryWrapper<>();
        q.eq("base_image_id", baseImageId).eq("status", "paused").orderByDesc("id").last("limit 1");
        return mapper.selectList(q).stream().findFirst().map(this::toView);
    }

    @Override
    public long countByStatus(String status) {
        return mapper.selectCount(new QueryWrapper<ImagePullTaskPO>().eq("status", status));
    }

    @Override
    public int failStaleRunning(long minutes) {
        return mapper.update(null, new UpdateWrapper<ImagePullTaskPO>()
                .eq("status", "running")
                .lt("started_at", OffsetDateTime.now().minusMinutes(Math.max(1, minutes)))
                .set("status", "failed").set("error_message", "stale running (worker restarted)")
                .set("finished_at", OffsetDateTime.now()));
    }

    @Override
    public int requeueStaleRunning(long minutes) {
        java.time.OffsetDateTime threshold = java.time.OffsetDateTime.now().minusMinutes(Math.max(0, minutes));
        // 超过最大尝试次数：判失败
        mapper.update(null, new UpdateWrapper<ImagePullTaskPO>()
                .eq("status", "running")
                .lt("started_at", threshold)
                .apply("attempts >= max_attempts")
                .set("status", "failed").set("error_message", "stale running (worker restarted)")
                .set("finished_at", java.time.OffsetDateTime.now()));
        // 其余：重新入队，下次执行从 .part 断点续传
        return mapper.update(null, new UpdateWrapper<ImagePullTaskPO>()
                .eq("status", "running")
                .lt("started_at", threshold)
                .apply("attempts < max_attempts")
                .set("status", "pending").set("started_at", null).set("retry_after", null)
                .set("error_message", "requeued after restart")
                .setSql("attempts = attempts + 1"));
    }

    @Override
    public int deleteFinished() {
        return mapper.delete(new QueryWrapper<ImagePullTaskPO>().in("status", "succeeded", "failed", "cancelled"));
    }

    @Override
    public int deleteFinishedPhysical() {
        return mapper.deleteFinishedPhysical();
    }

    @Override
    public int deleteFinishedByIds(java.util.Collection<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return 0;
        }
        return mapper.delete(new QueryWrapper<ImagePullTaskPO>().in("id", ids)
                .in("status", "succeeded", "failed", "cancelled"));
    }

    @Override
    public int deleteByIdsPhysical(java.util.Collection<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return 0;
        }
        return mapper.deleteByIdsPhysical(ids);
    }

    @Override
    public List<ImagePullTask> list(String status, String batchId, int limit) {
        QueryWrapper<ImagePullTaskPO> q = new QueryWrapper<>();
        if (status != null && !status.isBlank()) {
            q.eq("status", status);
        }
        if (batchId != null && !batchId.isBlank()) {
            q.eq("batch_id", batchId);
        }
        q.orderByDesc("id").last("limit " + Math.max(1, limit));
        return mapper.selectList(q).stream().map(this::toView).toList();
    }

    private ImagePullTask toView(ImagePullTaskPO po) {
        return new ImagePullTask(po.getId(), po.getTenantId(), po.getBaseImageId(), po.getBatchId(),
                po.getStatus(), po.getTotalBytes() == null ? 0 : po.getTotalBytes(),
                po.getDoneBytes() == null ? 0 : po.getDoneBytes(), po.getErrorMessage(),
                po.getAttempts() == null ? 0 : po.getAttempts(),
                po.getMaxAttempts() == null ? 2 : po.getMaxAttempts(), po.getRetryAfter(),
                po.getCreatedAt(), po.getStartedAt(), po.getFinishedAt());
    }
}
