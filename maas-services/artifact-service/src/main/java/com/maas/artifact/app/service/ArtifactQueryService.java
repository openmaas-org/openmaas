/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.artifact.app.service;

import com.maas.artifact.app.dto.ArtifactPageQuery;
import com.maas.artifact.domain.entity.ArtifactAudit;
import com.maas.artifact.domain.entity.ModelArtifact;
import com.maas.artifact.domain.repository.ArtifactAuditRepository;
import com.maas.artifact.domain.repository.ModelArtifactRepository;
import com.maas.artifact.domain.vo.ArtifactQuery;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.result.PageResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 制品读服务（app 层）。
 *
 * <p>分层：app。</p>
 */
@Service
public class ArtifactQueryService {

    private static final Logger log = LoggerFactory.getLogger(ArtifactQueryService.class);

    private final ModelArtifactRepository artifactRepository;
    private final ArtifactAuditRepository auditRepository;

    public ArtifactQueryService(ModelArtifactRepository artifactRepository,
                                ArtifactAuditRepository auditRepository) {
        this.artifactRepository = artifactRepository;
        this.auditRepository = auditRepository;
    }

    /**
     * 分页查询制品。
     *
     * @param query 查询条件
     * @return 分页结果
     */
    public PageResult<ModelArtifact> page(ArtifactPageQuery query) {
        ArtifactQuery domainQuery = new ArtifactQuery(
                query.keyword(), query.artifactType(), query.stage(), query.status(),
                query.baseModelId(), query.sourceJobId(), query.missing());
        PageResult<ModelArtifact> result = artifactRepository.page(domainQuery, query.page(), query.size());
        log.debug("[ARTIFACT QUERY] keyword={} type={} stage={} resultCount={}",
                query.keyword(), query.artifactType(), query.stage(), result.total());
        return result;
    }

    /**
     * 查询制品详情。
     *
     * @param id 制品 ID
     * @return 制品
     * @throws BizException 不存在返回 40400
     */
    public ModelArtifact detail(Long id) {
        ModelArtifact artifact = artifactRepository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "制品不存在"));
        log.debug("[ARTIFACT QUERY] detail artifactId={} found=true", id);
        return artifact;
    }

    /**
     * 查询制品审计轨迹（倒序）。
     *
     * @param id    制品 ID
     * @param limit 条数 1..200
     * @return 审计记录
     */
    public List<ArtifactAudit> audits(Long id, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 200));
        return auditRepository.listByArtifact(id, safeLimit);
    }

}
