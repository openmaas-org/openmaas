/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.maas.basemodel.domain.entity.ModelPullTask;
import com.maas.basemodel.domain.repository.ModelPullTaskRepository;
import com.maas.basemodel.domain.vo.PullStatus;
import com.maas.basemodel.domain.vo.PullTaskQuery;
import com.maas.basemodel.infrastructure.persistence.converter.ModelPullTaskConverter;
import com.maas.basemodel.infrastructure.persistence.mapper.ModelPullTaskMapper;
import com.maas.basemodel.infrastructure.persistence.po.ModelPullTaskPO;
import com.maas.common.core.result.PageResult;
import com.maas.common.mybatis.SearchText;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * 拉取任务仓储实现。
 *
 * <p>分层：infrastructure。</p>
 */
@Repository
public class ModelPullTaskRepositoryImpl implements ModelPullTaskRepository {

    private static final Logger log = LoggerFactory.getLogger(ModelPullTaskRepositoryImpl.class);

    private static final List<String> ACTIVE_STATUS =
            List.of(PullStatus.PENDING.wire(), PullStatus.RUNNING.wire());

    private final ModelPullTaskMapper mapper;

    public ModelPullTaskRepositoryImpl(ModelPullTaskMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Optional<ModelPullTask> findById(Long id) {
        Optional<ModelPullTask> result = Optional.ofNullable(ModelPullTaskConverter.toDomain(mapper.selectById(id)));
        log.debug("[DB QUERY] findPullTaskById={} found={}", id, result.isPresent());
        return result;
    }

    @Override
    public Optional<ModelPullTask> findActiveByBaseModelId(Long baseModelId) {
        LambdaQueryWrapper<ModelPullTaskPO> wrapper = new LambdaQueryWrapper<ModelPullTaskPO>()
                .eq(ModelPullTaskPO::getBaseModelId, baseModelId)
                .in(ModelPullTaskPO::getStatus, ACTIVE_STATUS)
                .orderByDesc(ModelPullTaskPO::getCreatedAt);
        Optional<ModelPullTask> result = firstOf(wrapper);
        log.debug("[DB QUERY] findActivePullTask baseModelId={} found={}", baseModelId, result.isPresent());
        return result;
    }

    @Override
    public Optional<ModelPullTask> findLatestByBaseModelId(Long baseModelId) {
        LambdaQueryWrapper<ModelPullTaskPO> wrapper = new LambdaQueryWrapper<ModelPullTaskPO>()
                .eq(ModelPullTaskPO::getBaseModelId, baseModelId)
                .orderByDesc(ModelPullTaskPO::getCreatedAt);
        return firstOf(wrapper);
    }

    @Override
    public List<ModelPullTask> findByStatus(PullStatus status) {
        LambdaQueryWrapper<ModelPullTaskPO> wrapper = new LambdaQueryWrapper<ModelPullTaskPO>()
                .eq(ModelPullTaskPO::getStatus, status.wire())
                .orderByAsc(ModelPullTaskPO::getCreatedAt);
        return mapper.selectList(wrapper).stream()
                .map(ModelPullTaskConverter::toDomain)
                .toList();
    }

    @Override
    public ModelPullTask save(ModelPullTask task) {        ModelPullTaskPO po = ModelPullTaskConverter.toPO(task);
        mapper.insert(po);
        log.debug("[DB QUERY] insertPullTask taskId={} status={}", po.getId(), po.getStatus());
        return ModelPullTaskConverter.toDomain(po);
    }

    @Override
    public int casUpdate(Long id, String expectedWire, int expectedVersion,
                         java.util.Map<String, Object> sets) {
        UpdateWrapper<ModelPullTaskPO> w = new UpdateWrapper<>();
        w.eq("id", id).eq("status", expectedWire).eq("version", expectedVersion);
        sets.forEach(w::set);
        w.set("version", expectedVersion + 1);
        return mapper.update(null, w);
    }

    @Override
    public java.util.List<ModelPullTask> listRunningStartedBefore(java.time.OffsetDateTime cutoff, int limit) {
        LambdaQueryWrapper<ModelPullTaskPO> w = new LambdaQueryWrapper<ModelPullTaskPO>()
                .eq(ModelPullTaskPO::getStatus, PullStatus.RUNNING.wire())
                .lt(ModelPullTaskPO::getStartedAt, cutoff)
                .orderByAsc(ModelPullTaskPO::getStartedAt)
                .last("limit " + Math.max(1, limit));
        return mapper.selectList(w).stream().map(ModelPullTaskConverter::toDomain).toList();
    }

    @Override
    public java.util.List<ModelPullTask> listRunningStaleBefore(java.time.OffsetDateTime cutoff, int limit) {
        LambdaQueryWrapper<ModelPullTaskPO> w = new LambdaQueryWrapper<ModelPullTaskPO>()
                .eq(ModelPullTaskPO::getStatus, PullStatus.RUNNING.wire())
                .lt(ModelPullTaskPO::getUpdatedAt, cutoff)
                .orderByAsc(ModelPullTaskPO::getUpdatedAt)
                .last("limit " + Math.max(1, limit));
        return mapper.selectList(w).stream().map(ModelPullTaskConverter::toDomain).toList();
    }

    @Override
    public java.util.List<ModelPullTask> listFailedFinishedBefore(java.time.OffsetDateTime cutoff, int limit) {
        LambdaQueryWrapper<ModelPullTaskPO> w = new LambdaQueryWrapper<ModelPullTaskPO>()
                .eq(ModelPullTaskPO::getStatus, PullStatus.FAILED.wire())
                .lt(ModelPullTaskPO::getFinishedAt, cutoff)
                .orderByAsc(ModelPullTaskPO::getFinishedAt)
                .last("limit " + Math.max(1, limit));
        return mapper.selectList(w).stream().map(ModelPullTaskConverter::toDomain).toList();
    }

    @Override
    public void update(ModelPullTask task) {
        mapper.updateById(ModelPullTaskConverter.toPO(task));
        log.debug("[DB QUERY] updatePullTask taskId={} status={} progress={}",
                task.getId(), task.getStatus(), task.getProgress());
    }

    @Override
    public PageResult<ModelPullTask> pageByBaseModelId(Long baseModelId, PullTaskQuery query,
                                                       long page, long size) {
        LambdaQueryWrapper<ModelPullTaskPO> wrapper = new LambdaQueryWrapper<ModelPullTaskPO>()
                .eq(ModelPullTaskPO::getBaseModelId, baseModelId)
                .eq(query.status() != null, ModelPullTaskPO::getStatus,
                        query.status() == null ? null : query.status().wire())
                .orderByDesc(ModelPullTaskPO::getCreatedAt);
        Page<ModelPullTaskPO> result = mapper.selectPage(new Page<>(page, size), wrapper);
        List<ModelPullTask> records = result.getRecords().stream()
                .map(ModelPullTaskConverter::toDomain)
                .toList();
        return PageResult.of(result.getCurrent(), result.getSize(), result.getTotal(), records);
    }

    @Override
    public PageResult<ModelPullTask> page(PullTaskQuery query, long page, long size) {
        LambdaQueryWrapper<ModelPullTaskPO> wrapper = new LambdaQueryWrapper<ModelPullTaskPO>()
                .eq(query.status() != null, ModelPullTaskPO::getStatus,
                        query.status() == null ? null : query.status().wire());
        // 来源筛选（hf/modelscope）
        if (query.source() != null && !query.source().isBlank()) {
            wrapper.eq(ModelPullTaskPO::getSource, query.source().trim().toLowerCase());
        }
        // 关键字：任务 ID（纯数字精确）或仓库 ID（模糊）
        String rawKw = query.keyword() == null ? null : query.keyword().trim();
        String kw = SearchText.contains(rawKw);
        if (kw != null) {
            Long kwId = null;
            if (rawKw != null && rawKw.matches("\\d+")) {
                try {
                    kwId = Long.parseLong(rawKw);
                } catch (NumberFormatException ignore) {
                    kwId = null;
                }
            }
            Long finalKwId = kwId;
            wrapper.and(w -> {
                w.apply("repo_id ILIKE {0}", kw);
                if (finalKwId != null) {
                    w.or().eq(ModelPullTaskPO::getId, finalKwId);
                }
            });
        }
        wrapper.orderByDesc(ModelPullTaskPO::getCreatedAt);
        Page<ModelPullTaskPO> result = mapper.selectPage(new Page<>(page, size), wrapper);
        List<ModelPullTask> records = result.getRecords().stream()
                .map(ModelPullTaskConverter::toDomain)
                .toList();
        log.debug("[DB QUERY] pagePullTasks size={} total={}", size, result.getTotal());
        return PageResult.of(result.getCurrent(), result.getSize(), result.getTotal(), records);
    }

    /** 取查询结果第一条。 */
    private Optional<ModelPullTask> firstOf(LambdaQueryWrapper<ModelPullTaskPO> wrapper) {
        List<ModelPullTaskPO> list = mapper.selectList(wrapper);
        return list.isEmpty() ? Optional.empty()
                : Optional.ofNullable(ModelPullTaskConverter.toDomain(list.get(0)));
    }

    private static final List<String> TERMINAL_STATUS =
            List.of(PullStatus.SUCCEEDED.wire(), PullStatus.ABANDONED.wire(), PullStatus.CANCELLED.wire());

    @Override
    public List<ModelPullTask> listTerminalBefore(java.time.OffsetDateTime cutoff, int limit) {
        LambdaQueryWrapper<ModelPullTaskPO> w = new LambdaQueryWrapper<ModelPullTaskPO>()
                .in(ModelPullTaskPO::getStatus, TERMINAL_STATUS)
                .lt(ModelPullTaskPO::getCreatedAt, cutoff)
                .orderByAsc(ModelPullTaskPO::getCreatedAt)
                .last("limit " + Math.max(1, limit));
        return mapper.selectList(w).stream().map(ModelPullTaskConverter::toDomain).toList();
    }

    @Override
    public List<ModelPullTask> listTerminalByModel(Long baseModelId, int limit) {
        LambdaQueryWrapper<ModelPullTaskPO> w = new LambdaQueryWrapper<ModelPullTaskPO>()
                .eq(ModelPullTaskPO::getBaseModelId, baseModelId)
                .in(ModelPullTaskPO::getStatus, TERMINAL_STATUS)
                .orderByDesc(ModelPullTaskPO::getCreatedAt);
        if (limit > 0) {
            w.last("limit " + limit);
        }
        return mapper.selectList(w).stream().map(ModelPullTaskConverter::toDomain).toList();
    }

    @Override
    public int logicDeleteByIds(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return 0;
        }
        return mapper.deleteByIds(ids);
    }

    @Override
    public List<Long> listDistinctBaseModelIds() {
        com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<ModelPullTaskPO> w =
                new com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<>();
        w.select("distinct base_model_id");
        return mapper.selectObjs(w).stream()
                .filter(java.util.Objects::nonNull)
                .map(o -> ((Number) o).longValue())
                .toList();
    }
}
