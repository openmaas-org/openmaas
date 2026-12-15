/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.maas.common.core.result.PageResult;
import com.maas.common.mybatis.SearchText;
import com.maas.dataset.domain.entity.Dataset;
import com.maas.dataset.domain.repository.DatasetRepository;
import com.maas.dataset.domain.vo.DatasetQuery;
import com.maas.dataset.infrastructure.persistence.converter.DatasetConverter;
import com.maas.dataset.infrastructure.persistence.mapper.DatasetMapper;
import com.maas.dataset.infrastructure.persistence.po.DatasetPO;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * 数据集仓储实现。
 *
 * <p>分层：infrastructure。租户过滤与逻辑删除由 MyBatis-Plus 拦截器自动完成。</p>
 */
@Repository
public class DatasetRepositoryImpl implements DatasetRepository {

    private final DatasetMapper mapper;

    public DatasetRepositoryImpl(DatasetMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Optional<Dataset> findById(Long id) {
        return Optional.ofNullable(DatasetConverter.toDomain(mapper.selectById(id)));
    }

    @Override
    public Optional<Dataset> findByNameAndVersion(String name, Integer version) {
        LambdaQueryWrapper<DatasetPO> wrapper = new LambdaQueryWrapper<DatasetPO>()
                .eq(DatasetPO::getName, name);
        if (version == null) {
            wrapper.isNull(DatasetPO::getVersion);
        } else {
            wrapper.eq(DatasetPO::getVersion, version);
        }
        List<DatasetPO> list = mapper.selectList(wrapper);
        return list.isEmpty() ? Optional.empty()
                : Optional.ofNullable(DatasetConverter.toDomain(list.get(0)));
    }

    @Override
    public List<Dataset> findBySource(String origin, String sourceRepoId) {
        if (sourceRepoId == null || sourceRepoId.isBlank()) {
            return List.of();
        }
        LambdaQueryWrapper<DatasetPO> wrapper = new LambdaQueryWrapper<DatasetPO>()
                .eq(origin != null && !origin.isBlank(), DatasetPO::getOrigin,
                        origin == null ? null : origin.trim().toLowerCase())
                .eq(DatasetPO::getSourceRepoId, sourceRepoId.trim())
                .eq(DatasetPO::getIsLatest, true)
                .orderByDesc(DatasetPO::getCreatedAt);
        return mapper.selectList(wrapper).stream()
                .map(DatasetConverter::toDomain)
                .toList();
    }

    @Override
    public Dataset save(Dataset dataset) {
        DatasetPO po = DatasetConverter.toPO(dataset);
        mapper.insert(po);
        return DatasetConverter.toDomain(po);
    }

    @Override
    public void update(Dataset dataset) {
        mapper.updateById(DatasetConverter.toPO(dataset));
    }

    @Override
    public void clearLatest(String name) {
        LambdaUpdateWrapper<DatasetPO> wrapper = new LambdaUpdateWrapper<DatasetPO>()
                .eq(DatasetPO::getName, name)
                .eq(DatasetPO::getIsLatest, true)
                .set(DatasetPO::getIsLatest, false);
        mapper.update(null, wrapper);
    }

    @Override
    public List<Dataset> findVersions(String name) {
        LambdaQueryWrapper<DatasetPO> wrapper = new LambdaQueryWrapper<DatasetPO>()
                .eq(DatasetPO::getName, name)
                .orderByDesc(DatasetPO::getVersion);
        return mapper.selectList(wrapper).stream()
                .map(DatasetConverter::toDomain)
                .toList();
    }

    @Override
    public PageResult<Dataset> page(DatasetQuery query, long page, long size) {
        LambdaQueryWrapper<DatasetPO> wrapper = new LambdaQueryWrapper<>();
        String kw = SearchText.contains(query.keyword());
        wrapper.apply(kw != null, "name ILIKE {0}", kw)
                .eq(query.taskType() != null, DatasetPO::getTaskType,
                        query.taskType() == null ? null : query.taskType().wire())
                .eq(query.purpose() != null, DatasetPO::getPurpose,
                        query.purpose() == null ? null : query.purpose().wire())
                .eq(query.status() != null, DatasetPO::getStatus,
                        query.status() == null ? null : query.status().wire())
                .eq(query.origin() != null && !query.origin().isBlank(), DatasetPO::getOrigin,
                        query.origin() == null ? null : query.origin().trim().toLowerCase())
                .isNull(isNone(query.format()), DatasetPO::getFormat)
                .eq(isReal(query.format()), DatasetPO::getFormat,
                        query.format() == null ? null : query.format().trim().toLowerCase())
                .ge(query.minRowCount() != null, DatasetPO::getRowCount, query.minRowCount())
                .le(query.maxRowCount() != null, DatasetPO::getRowCount, query.maxRowCount())
                .ge(query.minSizeBytes() != null, DatasetPO::getSizeBytes, query.minSizeBytes())
                .le(query.maxSizeBytes() != null, DatasetPO::getSizeBytes, query.maxSizeBytes())
                .eq(query.latestOnly(), DatasetPO::getIsLatest, true)
                .and(query.modality() != null && !query.modality().isBlank(), w -> {
                    String m = query.modality().trim().toLowerCase();
                    w.eq(DatasetPO::getModality, m);
                    if ("multimodal".equals(m)) {
                        w.or().eq(DatasetPO::getModality, "multi");
                    }
                })
                .orderByDesc(DatasetPO::getCreatedAt);
        Page<DatasetPO> result = mapper.selectPage(new Page<>(page, size), wrapper);
        List<Dataset> records = result.getRecords().stream()
                .map(DatasetConverter::toDomain)
                .toList();
        return PageResult.of(result.getCurrent(), result.getSize(), result.getTotal(), records);
    }

    /** 是否为“未标注”筛选（空值）。 */
    private static boolean isNone(String v) {
        return v != null && ("__none__".equalsIgnoreCase(v) || "none".equalsIgnoreCase(v));
    }

    /** 是否为真实取值筛选。 */
    private static boolean isReal(String v) {
        return v != null && !v.isBlank() && !isNone(v);
    }

    @Override
    public void softDelete(Long id) {
        mapper.deleteById(id);
    }
}
