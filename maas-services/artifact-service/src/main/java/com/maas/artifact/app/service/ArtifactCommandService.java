/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.artifact.app.service;

import com.maas.artifact.app.dto.ArtifactRegisterCmd;
import com.maas.artifact.app.support.ModelCardSupport;
import com.maas.artifact.domain.entity.ArtifactAudit;
import com.maas.artifact.domain.entity.ModelArtifact;
import com.maas.artifact.domain.repository.ArtifactAuditRepository;
import com.maas.artifact.domain.repository.ModelArtifactRepository;
import com.maas.artifact.domain.vo.ArtifactStage;
import com.maas.artifact.domain.vo.ArtifactStatus;
import com.maas.common.core.audit.AuditUser;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 制品写服务（app 层）。
 *
 * <p>分层：app。注册与阶段晋级；阶段规则内聚在 {@link ModelArtifact}。</p>
 */
@Service
public class ArtifactCommandService {

    private static final Logger log = LoggerFactory.getLogger(ArtifactCommandService.class);

    private final ModelArtifactRepository artifactRepository;
    private final ArtifactAuditRepository auditRepository;
    private final boolean autoPromote;

    public ArtifactCommandService(ModelArtifactRepository artifactRepository,
                                 ArtifactAuditRepository auditRepository,
                                 @org.springframework.beans.factory.annotation.Value("${maas.artifact.auto-promote:false}")
                                 boolean autoPromote) {
        this.artifactRepository = artifactRepository;
        this.auditRepository = auditRepository;
        this.autoPromote = autoPromote;
    }

    /**
     * 注册制品（默认 status=registered；开关开启则直接 available）；重名自动追加 -v2/-v3…。
     *
     * @param cmd 注册命令
     * @return 新建制品
     */
    @Transactional
    public ModelArtifact register(ArtifactRegisterCmd cmd) {
        ModelArtifact artifact = new ModelArtifact();
        artifact.setName(uniqueName(cmd.name()));
        artifact.setArtifactType(cmd.artifactType());
        artifact.setSourceType(cmd.sourceType());
        artifact.setSourceJobId(cmd.sourceJobId());
        artifact.setBaseModelId(cmd.baseModelId());
        artifact.setParentArtifactId(cmd.parentArtifactId());
        artifact.setStorageUri(cmd.storageUri());
        artifact.setFormat(cmd.format());
        artifact.setSizeBytes(cmd.sizeBytes());
        artifact.setChecksum(cmd.checksum());
        artifact.setSourceHash(cmd.sourceHash());
        artifact.setMetricsJson(cmd.metricsJson());
        artifact.setMode(cmd.mode());
        artifact.setPrecision(cmd.precision());
        artifact.setFilesJson(cmd.filesJson());
        artifact.setStage(ArtifactStage.DEV);
        artifact.setStatus(autoPromote ? ArtifactStatus.AVAILABLE : ArtifactStatus.REGISTERED);
        artifact.setDescription(cmd.description());
        ModelArtifact saved = artifactRepository.save(artifact);
        log.debug("[ARTIFACT REGISTER] artifactId={} name={} artifactType={} sourceType={} sourceJobId={} baseModelId={} status={} size={}",
                saved.getId(), saved.getName(), saved.getArtifactType(), saved.getSourceType(),
                saved.getSourceJobId(), saved.getBaseModelId(), saved.getStatus(), saved.getSizeBytes());
        return saved;
    }

    /** 同租户重名时追加 -v2/-v3…（不覆盖历史）。 */
    private String uniqueName(String base) {
        if (base == null || base.isBlank()) {
            return base;
        }
        String name = base;
        int v = 2;
        while (v < 100 && artifactRepository.existsByName(name)) {
            name = base + "-v" + v;
            v++;
        }
        return name;
    }

    /**
     * 晋级制品阶段（只前进）。
     *
     * @param id     制品 ID
     * @param target 目标阶段
     * @return 更新后的制品
     * @throws BizException 不存在 40400；非法迁移 40000
     */
    @Transactional
    public ModelArtifact promote(Long id, ArtifactStage target) {
        ModelArtifact artifact = artifactRepository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "制品不存在"));
        ArtifactStage fromStage = artifact.getStage();
        ArtifactStatus fromStatus = artifact.getStatus();
        if (target == ArtifactStage.PROD) {
            List<String> blockers = ModelCardSupport.releaseBlockers(
                    artifact.getEvalSummaryJson(), artifact.getModelCardJson());
            if (!blockers.isEmpty()) {
                throw new BizException(ErrorCode.ARTIFACT_RELEASE_GATE_FAILED,
                        "发布门禁未通过：" + String.join("；", blockers));
            }
        }
        try {
            artifact.promote(target);
        } catch (IllegalStateException ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, ex.getMessage());
        }
        if (target == ArtifactStage.PROD) {
            artifact.markAvailable();
        }
        artifactRepository.update(artifact);
        audit(artifact, "PROMOTE", fromStage, fromStatus, null);
        log.debug("[ARTIFACT PROMOTE] artifactId={} stage={} status={}",
                artifact.getId(), artifact.getStage(), artifact.getStatus());
        return artifact;
    }

    /**
     * 保存 Model Card（PROD 只读）。
     *
     * @param id           制品 ID
     * @param modelCardJson Model Card JSON
     * @return 更新后的制品
     * @throws BizException 不存在 40400；JSON 非法/字段缺失/PROD 只读 40000
     */
    @Transactional
    public ModelArtifact updateModelCard(Long id, String modelCardJson) {
        ModelArtifact artifact = artifactRepository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "制品不存在"));
        if (artifact.getStage() == ArtifactStage.PROD) {
            throw new BizException(ErrorCode.INVALID_PARAM, "PROD 制品 Model Card 只读");
        }
        List<String> blockers = ModelCardSupport.modelCardBlockers(modelCardJson);
        if (!blockers.isEmpty()) {
            throw new BizException(ErrorCode.INVALID_PARAM,
                    "Model Card 校验失败：" + String.join("；", blockers));
        }
        artifact.setModelCardJson(modelCardJson);
        artifactRepository.update(artifact);
        audit(artifact, "MODEL_CARD_UPDATE", artifact.getStage(), artifact.getStatus(),
                "{\"complete\":true}");
        log.debug("[ARTIFACT MODEL CARD] artifactId={} length={}",
                artifact.getId(), modelCardJson.length());
        return artifact;
    }

    /**
     * 回写评测摘要（由 eval-service 调用）。
     *
     * @param id              制品 ID
     * @param evalSummaryJson 评测摘要 JSON
     * @return 更新后的制品
     * @throws BizException 不存在 40400
     */
    @Transactional
    public ModelArtifact updateEvalSummary(Long id, String evalSummaryJson) {
        ModelArtifact artifact = artifactRepository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "制品不存在"));
        artifact.setEvalSummaryJson(evalSummaryJson);
        artifactRepository.update(artifact);
        audit(artifact, "EVAL_SUMMARY_UPDATE", artifact.getStage(), artifact.getStatus(),
                "{\"summaryUpdated\":true}");
        log.debug("[ARTIFACT EVAL SUMMARY] artifactId={} summaryLength={}",
                artifact.getId(), evalSummaryJson == null ? 0 : evalSummaryJson.length());
        return artifact;
    }

    /** 追加审计记录；审计失败不影响主流程。 */
    private void audit(ModelArtifact artifact, String action, ArtifactStage fromStage,
                       ArtifactStatus fromStatus, String detailJson) {
        try {
            ArtifactAudit audit = new ArtifactAudit();
            audit.setArtifactId(artifact.getId());
            audit.setAction(action);
            audit.setFromStage(fromStage == null ? null : fromStage.wire());
            audit.setToStage(artifact.getStage() == null ? null : artifact.getStage().wire());
            audit.setFromStatus(fromStatus == null ? null : fromStatus.wire());
            audit.setToStatus(artifact.getStatus() == null ? null : artifact.getStatus().wire());
            String actor = AuditUser.current();
            audit.setActor(actor == null || actor.isBlank() ? "system" : actor);
            audit.setDetailJson(detailJson);
            auditRepository.save(audit);
        } catch (RuntimeException ex) {
            log.warn("[ARTIFACT AUDIT] action={} artifactId={} error={}",
                    action, artifact.getId(), ex.getMessage());
        }
    }

}
