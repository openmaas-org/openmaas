/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.assistant.infrastructure.persistence.repository;

import com.maas.assistant.domain.entity.ContextSnapshot;
import com.maas.assistant.domain.repository.ContextSnapshotRepository;
import com.maas.assistant.infrastructure.persistence.converter.ContextSnapshotConverter;
import com.maas.assistant.infrastructure.persistence.mapper.ContextSnapshotMapper;
import com.maas.assistant.infrastructure.persistence.po.ContextSnapshotPO;
import org.springframework.stereotype.Repository;

/**
 * 上下文快照仓储实现（MyBatis-Plus）。
 *
 * <p>分层：infrastructure。</p>
 */
@Repository
public class ContextSnapshotRepositoryImpl implements ContextSnapshotRepository {

    private final ContextSnapshotMapper mapper;

    public ContextSnapshotRepositoryImpl(ContextSnapshotMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public ContextSnapshot save(ContextSnapshot snapshot) {
        ContextSnapshotPO po = ContextSnapshotConverter.toPo(snapshot);
        mapper.insert(po);
        snapshot.setId(po.getId());
        return snapshot;
    }
}
