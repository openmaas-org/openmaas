/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.maas.common.core.result.PageResult;
import com.maas.common.mybatis.SearchText;
import com.maas.image.domain.entity.BuildTask;
import com.maas.image.domain.repository.BuildTaskRepository;
import com.maas.image.domain.vo.BuildStatus;
import com.maas.image.infrastructure.persistence.mapper.BuildTaskMapper;
import com.maas.image.infrastructure.persistence.po.BuildTaskPO;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

/** 构建任务仓储实现。 */
@Repository
public class BuildTaskRepositoryImpl implements BuildTaskRepository {

    private final BuildTaskMapper mapper;

    public BuildTaskRepositoryImpl(BuildTaskMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Optional<BuildTask> findById(Long id) {
        return Optional.ofNullable(toDomain(mapper.selectById(id)));
    }

    @Override
    public BuildTask save(BuildTask task) {
        BuildTaskPO po = toPO(task);
        po.setCreatedAt(OffsetDateTime.now());
        mapper.insert(po);
        return toDomain(po);
    }

    @Override
    public void update(BuildTask task) {
        BuildTaskPO po = toPO(task);
        po.setUpdatedAt(OffsetDateTime.now());
        mapper.updateById(po);
    }

    @Override
    public int casUpdate(Long id, String expectStatus, int expectVersion, java.util.Map<String, Object> sets) {
        com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper<BuildTaskPO> w =
                new com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper<>();
        w.eq("id", id).eq("status", expectStatus).eq("version", expectVersion);
        if (sets != null) {
            sets.forEach(w::set);
        }
        w.set("updated_at", OffsetDateTime.now());
        w.setSql("version = version + 1");
        return mapper.update(null, w);
    }

    @Override
    public void updateHeartbeat(Long id, String phase, OffsetDateTime phaseStartedAt,
                                OffsetDateTime heartbeatDeadline) {
        com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper<BuildTaskPO> w =
                new com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper<>();
        w.eq("id", id);
        if (phase != null) {
            w.set("phase", phase);
        }
        if (phaseStartedAt != null) {
            w.set("phase_started_at", phaseStartedAt);
        }
        if (heartbeatDeadline != null) {
            w.set("heartbeat_deadline", heartbeatDeadline);
        }
        w.set("updated_at", OffsetDateTime.now());
        mapper.update(null, w);
    }

    @Override
    public List<BuildTask> listRunningTimedOut(OffsetDateTime now, int limit) {
        return mapper.selectList(new LambdaQueryWrapper<BuildTaskPO>()
                        .eq(BuildTaskPO::getStatus, BuildStatus.RUNNING.wire())
                        .isNotNull(BuildTaskPO::getHeartbeatDeadline)
                        .lt(BuildTaskPO::getHeartbeatDeadline, now)
                        .orderByAsc(BuildTaskPO::getHeartbeatDeadline)
                        .last("limit " + Math.max(1, limit)))
                .stream().map(this::toDomain).toList();
    }

    @Override
    public List<BuildTask> listCancellingStale(OffsetDateTime deadline, int limit) {
        return mapper.selectList(new LambdaQueryWrapper<BuildTaskPO>()
                        .eq(BuildTaskPO::getStatus, BuildStatus.CANCELLING.wire())
                        .isNotNull(BuildTaskPO::getPhaseStartedAt)
                        .lt(BuildTaskPO::getPhaseStartedAt, deadline)
                        .last("limit " + Math.max(1, limit)))
                .stream().map(this::toDomain).toList();
    }

    @Override
    public List<BuildTask> listFinishedSince(OffsetDateTime since, int limit) {
        return mapper.selectList(new LambdaQueryWrapper<BuildTaskPO>()
                        .in(BuildTaskPO::getStatus, BuildStatus.SUCCEEDED.wire(), BuildStatus.FAILED.wire(),
                                BuildStatus.CANCELLED.wire(), BuildStatus.ABANDONED.wire())
                        .isNotNull(BuildTaskPO::getFinishedAt)
                        .ge(BuildTaskPO::getFinishedAt, since)
                        .orderByDesc(BuildTaskPO::getFinishedAt)
                        .last("limit " + Math.max(1, limit)))
                .stream().map(this::toDomain).toList();
    }

    @Override
    public List<BuildTask> listDueRetry(OffsetDateTime now, int limit) {
        return mapper.selectList(new LambdaQueryWrapper<BuildTaskPO>()
                        .eq(BuildTaskPO::getStatus, BuildStatus.FAILED.wire())
                        .eq(BuildTaskPO::getErrorClass, "retryable")
                        .isNotNull(BuildTaskPO::getNextRetryAt)
                        .le(BuildTaskPO::getNextRetryAt, now)
                        .orderByAsc(BuildTaskPO::getNextRetryAt)
                        .last("limit " + Math.max(1, limit)))
                .stream().map(this::toDomain).toList();
    }

    @Override
    public void clearRetryState(Long id, int retryCount) {
        mapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper<BuildTaskPO>()
                .eq("id", id)
                .set("retry_count", retryCount)
                .set("next_retry_at", null)
                .set("error_code", null)
                .set("error_message", null)
                .set("error_class", null)
                .set("updated_at", OffsetDateTime.now()));
    }

    @Override
    public Optional<BuildTask> findActiveBySpecHash(Long tenantId, String specHash) {
        if (specHash == null) {
            return Optional.empty();
        }
        return mapper.selectList(new LambdaQueryWrapper<BuildTaskPO>()
                        .eq(BuildTaskPO::getTenantId, tenantId).eq(BuildTaskPO::getSpecHash, specHash)
                        .in(BuildTaskPO::getStatus, List.of("pending", "queued", "running", "paused", "cancelling"))
                        .orderByDesc(BuildTaskPO::getId).last("limit 1"))
                .stream().findFirst().map(this::toDomain);
    }

    @Override
    public Optional<BuildTask> findLatestSucceededBySpecHash(Long tenantId, String specHash) {
        if (specHash == null) {
            return Optional.empty();
        }
        return mapper.selectList(new LambdaQueryWrapper<BuildTaskPO>()
                        .eq(BuildTaskPO::getTenantId, tenantId).eq(BuildTaskPO::getSpecHash, specHash)
                        .eq(BuildTaskPO::getStatus, BuildStatus.SUCCEEDED.wire())
                        .orderByDesc(BuildTaskPO::getId).last("limit 1"))
                .stream().findFirst().map(this::toDomain);
    }

    @Override
    public List<BuildTask> listDispatchable(int limit) {
        QueryWrapper<BuildTaskPO> q = new QueryWrapper<>();
        q.eq("status", BuildStatus.PENDING.wire())
                .and(w -> w.isNull("reason").or().eq("reason", "ready"))
                .orderByAsc("id").last("limit " + Math.max(1, limit));
        return mapper.selectList(q).stream().map(this::toDomain).toList();
    }

    @Override
    public List<BuildTask> listWaitingDependency(int limit) {
        QueryWrapper<BuildTaskPO> q = new QueryWrapper<>();
        q.eq("status", BuildStatus.PENDING.wire()).eq("reason", "waiting_for_dependency")
                .orderByAsc("id").last("limit " + Math.max(1, limit));
        return mapper.selectList(q).stream().map(this::toDomain).toList();
    }

    @Override
    public void setReason(Long id, String reason) {
        mapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper<BuildTaskPO>()
                .eq("id", id).set("reason", reason).set("updated_at", OffsetDateTime.now()));
    }

    @Override
    public void setDependencyDigests(Long id, String json) {
        String safe = json == null ? "[]" : json.replace("'", "''");
        mapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper<BuildTaskPO>()
                .eq("id", id).setSql("dependency_digests = '" + safe + "'::jsonb")
                .set("updated_at", OffsetDateTime.now()));
    }

    @Override
    public Optional<BuildTask> findLatestByOutputRepository(String outputRepository) {
        if (outputRepository == null || outputRepository.isBlank()) {
            return Optional.empty();
        }
        return mapper.selectList(new LambdaQueryWrapper<BuildTaskPO>()
                        .eq(BuildTaskPO::getOutputRepository, outputRepository)
                        .orderByDesc(BuildTaskPO::getId).last("limit 1"))
                .stream().findFirst().map(this::toDomain);
    }

    @Override
    public List<BuildTask> listAbandonedByDependency(int limit) {
        return mapper.selectList(new LambdaQueryWrapper<BuildTaskPO>()
                        .eq(BuildTaskPO::getStatus, BuildStatus.ABANDONED.wire())
                        .eq(BuildTaskPO::getErrorCode, "DEPENDENCY_FAILED")
                        .orderByAsc(BuildTaskPO::getId).last("limit " + Math.max(1, limit)))
                .stream().map(this::toDomain).toList();
    }

    @Override
    public Optional<BuildTask> findPreviousSucceededBySpecHash(Long tenantId, String specHash, Long excludeId) {
        if (specHash == null) {
            return Optional.empty();
        }
        return mapper.selectList(new LambdaQueryWrapper<BuildTaskPO>()
                        .eq(BuildTaskPO::getTenantId, tenantId).eq(BuildTaskPO::getSpecHash, specHash)
                        .eq(BuildTaskPO::getStatus, BuildStatus.SUCCEEDED.wire())
                        .ne(excludeId != null, BuildTaskPO::getId, excludeId)
                        .orderByDesc(BuildTaskPO::getId).last("limit 1"))
                .stream().findFirst().map(this::toDomain);
    }

    @Override
    public PageResult<BuildTask> page(BuildStatus status, long page, long size) {
        LambdaQueryWrapper<BuildTaskPO> q = new LambdaQueryWrapper<>();
        q.eq(status != null, BuildTaskPO::getStatus, status == null ? null : status.wire())
                .orderByDesc(BuildTaskPO::getCreatedAt);
        Page<BuildTaskPO> result = mapper.selectPage(new Page<>(page, size), q);
        List<BuildTask> records = result.getRecords().stream().map(this::toDomain).toList();
        return PageResult.of(result.getCurrent(), result.getSize(), result.getTotal(), records);
    }

    @Override
    public PageResult<BuildTask> page(java.util.List<BuildStatus> statuses, String keyword,
                                      OffsetDateTime from, OffsetDateTime to, String sort, long page, long size) {
        LambdaQueryWrapper<BuildTaskPO> q = new LambdaQueryWrapper<>();
        if (statuses != null && !statuses.isEmpty()) {
            q.in(BuildTaskPO::getStatus, statuses.stream().map(BuildStatus::wire).toList());
        }
        if (keyword != null && !keyword.isBlank()) {
            String kw = SearchText.contains(keyword);
            q.and(kw != null, w -> w.apply("image_repository ILIKE {0}", kw)
                    .or().apply("cast(id as text) ILIKE {0}", kw)
                    .or().apply("spec_id in (select id from image.image_spec where name ILIKE {0})", kw));
        }
        if (from != null) {
            q.ge(BuildTaskPO::getCreatedAt, from);
        }
        if (to != null) {
            q.le(BuildTaskPO::getCreatedAt, to);
        }
        if ("updated".equalsIgnoreCase(sort)) {
            q.orderByDesc(BuildTaskPO::getUpdatedAt);
        } else {
            q.orderByDesc(BuildTaskPO::getCreatedAt);
        }
        Page<BuildTaskPO> result = mapper.selectPage(new Page<>(page, size), q);
        return PageResult.of(result.getCurrent(), result.getSize(), result.getTotal(),
                result.getRecords().stream().map(this::toDomain).toList());
    }

    @Override
    public java.util.Map<String, Long> countByStatus() {
        java.util.Map<String, Long> out = new java.util.LinkedHashMap<>();
        for (java.util.Map<String, Object> row : mapper.selectMaps(
                new QueryWrapper<BuildTaskPO>().select("status", "count(*) as cnt").groupBy("status"))) {
            Object s = row.get("status");
            Object c = row.get("cnt");
            if (s != null && c != null) {
                out.put(String.valueOf(s), ((Number) c).longValue());
            }
        }
        return out;
    }

    @Override
    public List<BuildTask> findByStatus(BuildStatus status) {
        return mapper.selectList(new LambdaQueryWrapper<BuildTaskPO>()
                        .eq(BuildTaskPO::getStatus, status.wire())
                        .orderByAsc(BuildTaskPO::getCreatedAt))
                .stream().map(this::toDomain).toList();
    }

    @Override
    public PageResult<BuildTask> pageBySpecId(Long specId, long page, long size) {
        LambdaQueryWrapper<BuildTaskPO> q = new LambdaQueryWrapper<>();
        q.eq(BuildTaskPO::getSpecId, specId).orderByDesc(BuildTaskPO::getCreatedAt);
        Page<BuildTaskPO> result = mapper.selectPage(new Page<>(page, size), q);
        return PageResult.of(result.getCurrent(), result.getSize(), result.getTotal(),
                result.getRecords().stream().map(this::toDomain).toList());
    }

    @Override
    public java.util.Map<Long, Long> countsBySpecIds(java.util.List<Long> specIds) {
        java.util.Map<Long, Long> out = new java.util.HashMap<>();
        if (specIds == null || specIds.isEmpty()) {
            return out;
        }
        QueryWrapper<BuildTaskPO> q = new QueryWrapper<>();
        q.select("spec_id", "count(*) as cnt").in("spec_id", specIds).groupBy("spec_id");
        for (var row : mapper.selectMaps(q)) {
            Object id = row.get("spec_id");
            Object cnt = row.get("cnt");
            if (id != null && cnt != null) {
                out.put(((Number) id).longValue(), ((Number) cnt).longValue());
            }
        }
        return out;
    }

    @Override
    public java.util.Map<Long, BuildTask> latestBySpecIds(java.util.List<Long> specIds) {
        java.util.Map<Long, BuildTask> out = new java.util.HashMap<>();
        if (specIds == null || specIds.isEmpty()) {
            return out;
        }
        LambdaQueryWrapper<BuildTaskPO> q = new LambdaQueryWrapper<>();
        q.in(BuildTaskPO::getSpecId, specIds).orderByDesc(BuildTaskPO::getId);
        for (BuildTaskPO po : mapper.selectList(q)) {
            if (po.getSpecId() != null && !out.containsKey(po.getSpecId())) {
                out.put(po.getSpecId(), toDomain(po));
            }
        }
        return out;
    }

    private BuildTask toDomain(BuildTaskPO po) {
        if (po == null) {
            return null;
        }
        BuildTask t = new BuildTask();
        t.setId(po.getId());
        t.setSpecId(po.getSpecId());
        t.setSpecJson(po.getSpecJson());
        t.setStatus(BuildStatus.fromWire(po.getStatus()));
        t.setNodeId(po.getNodeId());
        t.setBuilderName(po.getBuilderName());
        t.setBuilderHost(po.getBuilderHost());
        t.setProgress(po.getProgress());
        t.setPhase(po.getPhase());
        t.setImageRepository(po.getImageRepository());
        t.setImageDigest(po.getImageDigest());
        t.setImageSizeBytes(po.getImageSizeBytes());
        t.setErrorCode(po.getErrorCode());
        t.setErrorMessage(po.getErrorMessage());
        t.setRetryCount(po.getRetryCount());
        t.setMaxRetries(po.getMaxRetries());
        t.setSubmittedAt(po.getSubmittedAt());
        t.setStartedAt(po.getStartedAt());
        t.setFinishedAt(po.getFinishedAt());
        t.setCreatedAt(po.getCreatedAt());
        t.setUpdatedAt(po.getUpdatedAt());
        t.setVersion(po.getVersion());
        t.setErrorClass(po.getErrorClass());
        t.setSpecHash(po.getSpecHash());
        t.setReason(po.getReason());
        t.setOutputRepository(po.getOutputRepository());
        t.setDockerfile(po.getDockerfile());
        t.setSource(po.getSource());
        t.setActor(po.getActor());
        t.setNextRetryAt(po.getNextRetryAt());
        return t;
    }

    private BuildTaskPO toPO(BuildTask t) {
        BuildTaskPO po = new BuildTaskPO();
        po.setId(t.getId());
        po.setSpecId(t.getSpecId());
        po.setSpecJson(t.getSpecJson());
        po.setStatus(t.getStatus() == null ? null : t.getStatus().wire());
        po.setNodeId(t.getNodeId());
        po.setBuilderName(t.getBuilderName());
        po.setBuilderHost(t.getBuilderHost());
        po.setProgress(t.getProgress());
        po.setPhase(t.getPhase());
        po.setImageRepository(t.getImageRepository());
        po.setImageDigest(t.getImageDigest());
        po.setImageSizeBytes(t.getImageSizeBytes());
        po.setErrorCode(t.getErrorCode());
        po.setErrorMessage(t.getErrorMessage());
        po.setRetryCount(t.getRetryCount());
        po.setMaxRetries(t.getMaxRetries());
        po.setVersion(t.getVersion());
        po.setErrorClass(t.getErrorClass());
        po.setSpecHash(t.getSpecHash());
        po.setReason(t.getReason());
        po.setOutputRepository(t.getOutputRepository());
        po.setDockerfile(t.getDockerfile());
        po.setSource(t.getSource());
        po.setActor(t.getActor());
        po.setNextRetryAt(t.getNextRetryAt());
        po.setSubmittedAt(t.getSubmittedAt());
        po.setStartedAt(t.getStartedAt());
        po.setFinishedAt(t.getFinishedAt());
        po.setCreatedAt(t.getCreatedAt());
        po.setUpdatedAt(t.getUpdatedAt());
        return po;
    }

    @Override
    public long countByStatus(BuildStatus status) {
        QueryWrapper<BuildTaskPO> q = new QueryWrapper<>();
        q.eq("status", status.name());
        return mapper.selectCount(q);
    }
}
