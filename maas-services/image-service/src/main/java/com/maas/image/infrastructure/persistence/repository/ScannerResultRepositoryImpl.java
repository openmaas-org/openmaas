/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.maas.image.domain.repository.ScannerResultRepository;
import com.maas.image.domain.vo.ScannerResult;
import com.maas.image.infrastructure.persistence.mapper.ScannerResultMapper;
import com.maas.image.infrastructure.persistence.po.ScannerResultPO;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.Optional;

/** 镜像扫描结果仓储实现。 */
@Repository
public class ScannerResultRepositoryImpl implements ScannerResultRepository {

    private final ScannerResultMapper mapper;

    public ScannerResultRepositoryImpl(ScannerResultMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Optional<ScannerResult> findBySubject(String subjectType, Long subjectId) {
        QueryWrapper<ScannerResultPO> q = new QueryWrapper<>();
        q.eq("subject_type", subjectType).eq("subject_id", subjectId).last("limit 1");
        return Optional.ofNullable(mapper.selectOne(q)).map(this::toView);
    }

    @Override
    public void upsert(ScannerResult scan) {
        ScannerResultPO po = mapper.selectOne(new QueryWrapper<ScannerResultPO>()
                .eq("subject_type", scan.subjectType()).eq("subject_id", scan.subjectId()).last("limit 1"));
        if (po == null) {
            po = new ScannerResultPO();
            po.setTenantId(scan.tenantId());
            po.setSubjectType(scan.subjectType());
            po.setSubjectId(scan.subjectId());
            po.setCreatedAt(OffsetDateTime.now());
            apply(po, scan);
            try {
                mapper.insert(po);
            } catch (org.springframework.dao.DataIntegrityViolationException ex) {
                // 并发扫描同一 subject：唯一约束冲突 -> 回退为更新
                ScannerResultPO existing = mapper.selectOne(new QueryWrapper<ScannerResultPO>()
                        .eq("subject_type", scan.subjectType()).eq("subject_id", scan.subjectId()).last("limit 1"));
                if (existing != null) {
                    apply(existing, scan);
                    mapper.updateById(existing);
                } else {
                    throw ex;
                }
            }
        } else {
            apply(po, scan);
            mapper.updateById(po);
        }
    }

    private void apply(ScannerResultPO po, ScannerResult scan) {
        po.setScanner(scan.scanner());
        po.setScannerVersion(scan.scannerVersion());
        if (scan.sbomJson() != null) {
            po.setSbomJson(scan.sbomJson());
        }
        if (scan.scanJson() != null) {
            po.setScanJson(scan.scanJson());
        }
        if (scan.status() != null) {
            po.setStatus(scan.status());
        }
        if (scan.scannedAt() != null) {
            po.setScannedAt(scan.scannedAt());
        }
        po.setUpdatedAt(OffsetDateTime.now());
    }

    private ScannerResult toView(ScannerResultPO po) {
        return new ScannerResult(po.getId(), po.getTenantId(), po.getSubjectType(), po.getSubjectId(),
                po.getScanner(), po.getScannerVersion(), po.getSbomJson(), po.getScanJson(), po.getStatus(),
                po.getScannedAt(), po.getCreatedAt(), po.getUpdatedAt());
    }
}
