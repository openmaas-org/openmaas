/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.app.service;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.dataset.app.dto.DatasetCreateCmd;
import com.maas.dataset.app.dto.DatasetUpdateCmd;
import com.maas.dataset.app.support.DatasetAssetName;
import com.maas.dataset.domain.entity.Dataset;
import com.maas.dataset.domain.entity.DatasetAsset;
import com.maas.dataset.domain.repository.DatasetAssetRepository;
import com.maas.dataset.domain.repository.DatasetRepository;
import com.maas.dataset.domain.vo.DatasetReleaseStatus;
import com.maas.dataset.domain.vo.DatasetStatus;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 数据集写服务（app 层）。
 *
 * <p>分层：app。负责事务边界与流程编排；原子业务规则内聚在 {@link Dataset}。</p>
 */
@Service
public class DatasetCommandService {

    private final DatasetRepository datasetRepository;
    private final DatasetAssetRepository assetRepository;
    private final DatasetReferenceGuard referenceGuard;
    private final ObjectMapper objectMapper;

    public DatasetCommandService(DatasetRepository datasetRepository,
                                 DatasetAssetRepository assetRepository,
                                 DatasetReferenceGuard referenceGuard,
                                 ObjectMapper objectMapper) {
        this.datasetRepository = datasetRepository;
        this.assetRepository = assetRepository;
        this.referenceGuard = referenceGuard;
        this.objectMapper = objectMapper;
    }

    /**
     * 注册数据集（status=created，默认 version=1）。
     *
     * @param cmd 注册命令
     * @return 新建数据集
     * @throws BizException 同名同版本已存在返回 40901
     */
    @Transactional
    public Dataset create(DatasetCreateCmd cmd) {
        int version = cmd.version() == null ? 1 : cmd.version();
        datasetRepository.findByNameAndVersion(cmd.name(), version).ifPresent(existing -> {
            throw new BizException(ErrorCode.DATASET_DUPLICATE);
        });
        if (version > 1) {
            datasetRepository.clearLatest(cmd.name());
        }
        DatasetAsset asset = resolveAsset(cmd);
        Dataset dataset = new Dataset();
        dataset.setAssetId(asset.getId());
        dataset.setName(cmd.name());
        dataset.setDisplayName(cmd.displayName() != null ? cmd.displayName() : asset.getDisplayName());
        dataset.setTaskType(cmd.taskType());
        dataset.setModality(cmd.modality());
        dataset.setFormat(cmd.format());
        dataset.setSchemaJson(cmd.schemaJson());
        dataset.setVersion(version);
        dataset.setIsLatest(true);
        dataset.setLabelStudioProjectId(cmd.labelStudioProjectId());
        dataset.setAnnotationStatus(cmd.annotationStatus());
        dataset.setStatus(DatasetStatus.CREATED);
        dataset.setReleaseStatus(DatasetReleaseStatus.DRAFT);
        dataset.setOrigin(cmd.origin() == null || cmd.origin().isBlank() ? "upload" : cmd.origin());
        dataset.setSourceRepoId(cmd.sourceRepoId() == null || cmd.sourceRepoId().isBlank()
                ? null : cmd.sourceRepoId().trim());
        dataset.setDescription(cmd.description());
        dataset.setLicenseJson(cmd.licenseJson());
        dataset.setTagsJson(tagsJson(cmd.tags()));
        dataset.setPurpose(asset.getPurpose());
        dataset.setLeakageGroup(cmd.leakageGroup());
        return datasetRepository.save(dataset);
    }

    /**
     * 更新描述性字段；null 保持原值。
     *
     * @param id  数据集 ID
     * @param cmd 更新命令
     * @return 更新后的数据集
     * @throws BizException 不存在返回 40400
     */
    @Transactional
    public Dataset update(Long id, DatasetUpdateCmd cmd) {
        Dataset dataset = requireDataset(id);
        dataset.updateBasic(
                cmd.description() != null ? cmd.description() : dataset.getDescription(),
                cmd.modality() != null ? cmd.modality() : dataset.getModality(),
                cmd.schemaJson() != null ? cmd.schemaJson() : dataset.getSchemaJson());
        if (cmd.displayName() != null) {
            dataset.setDisplayName(cmd.displayName().isBlank() ? null : cmd.displayName().trim());
            assetRepository.findByName(dataset.getName()).ifPresent(asset -> {
                asset.setDisplayName(dataset.getDisplayName());
                assetRepository.update(asset);
            });
        }
        if (cmd.taskType() != null) {
            dataset.setTaskType(cmd.taskType());
        }
        if (cmd.format() != null) {
            dataset.setFormat(cmd.format());
        }
        if (cmd.tags() != null) {
            dataset.setTagsJson(tagsJson(cmd.tags()));
        }
        if (cmd.purpose() != null) {
            dataset.setPurpose(cmd.purpose());
        }
        if (cmd.leakageGroup() != null) {
            dataset.setLeakageGroup(cmd.leakageGroup().isBlank() ? null : cmd.leakageGroup().trim());
        }
        if (cmd.licenseJson() != null) {
            dataset.setLicenseJson(cmd.licenseJson().isBlank() ? null : cmd.licenseJson());
        }
        if (cmd.splitJson() != null) {
            dataset.setSplitJson(cmd.splitJson().isBlank() ? null : cmd.splitJson());
        }
        if (cmd.provenanceJson() != null) {
            dataset.setProvenanceJson(cmd.provenanceJson().isBlank() ? null : cmd.provenanceJson());
        }
        datasetRepository.update(dataset);
        return dataset;
    }

    /**
     * 基于现有版本创建下一版本（复制元信息，status=created，存储字段清空）。
     *
     * <p>新版本成为最新版本，历史版本 is_latest 置否；需重新上传文件。</p>
     *
     * @param id 当前版本数据集 ID
     * @return 新版本数据集
     * @throws BizException 源不存在 40400；目标版本已存在 40904
     */
    @Transactional
    public Dataset createNextVersion(Long id) {
        Dataset current = requireDataset(id);
        int nextVersion = current.getVersion() + 1;
        datasetRepository.findByNameAndVersion(current.getName(), nextVersion).ifPresent(existing -> {
            throw new BizException(ErrorCode.DATASET_DUPLICATE, "目标版本已存在: v" + nextVersion);
        });
        datasetRepository.clearLatest(current.getName());
        Dataset next = new Dataset();
        next.setAssetId(current.getAssetId());
        next.setName(current.getName());
        next.setDisplayName(current.getDisplayName());
        next.setPurpose(current.getPurpose());
        next.setLeakageGroup(current.getLeakageGroup());
        next.setReleaseStatus(DatasetReleaseStatus.DRAFT);
        next.setTaskType(current.getTaskType());
        next.setModality(current.getModality());
        next.setFormat(current.getFormat());
        next.setSchemaJson(current.getSchemaJson());
        next.setVersion(nextVersion);
        next.setIsLatest(true);
        next.setLabelStudioProjectId(current.getLabelStudioProjectId());
        next.setAnnotationStatus(current.getAnnotationStatus());
        next.setStatus(DatasetStatus.CREATED);
        next.setOrigin(current.getOrigin());
        next.setSourceRepoId(current.getSourceRepoId());
        next.setDescription(current.getDescription());
        next.setLicenseJson(current.getLicenseJson());
        next.setTagsJson(current.getTagsJson());
        next.setPurpose(current.getPurpose());
        next.setLeakageGroup(current.getLeakageGroup());
        return datasetRepository.save(next);
    }

    /**
     * 冻结金标/保真集；冻结后内容不可静默覆盖。
     *
     * @param id 数据集 ID
     * @return 冻结后的数据集
     * @throws BizException 不存在 40400；用途不允许冻结 40000
     */
    @Transactional
    public Dataset freeze(Long id) {
        Dataset dataset = requireDataset(id);
        if (dataset.getFrozenAt() != null) {
            return dataset;
        }
        if (dataset.getPurpose() != com.maas.dataset.domain.vo.DatasetPurpose.GOLDEN
                && dataset.getPurpose() != com.maas.dataset.domain.vo.DatasetPurpose.FIDELITY) {
            throw new BizException(ErrorCode.DATASET_OPERATION_NOT_ALLOWED, "仅金标/保真集允许冻结");
        }
        dataset.setFrozenAt(java.time.OffsetDateTime.now());
        if (dataset.getReleaseStatus() != DatasetReleaseStatus.RELEASED) {
            dataset.setReleaseStatus(DatasetReleaseStatus.RELEASED);
            dataset.setReleasedAt(java.time.OffsetDateTime.now());
        }
        datasetRepository.update(dataset);
        return dataset;
    }

    /**
     * 发布数据版本；发布后内容不可原地修改。
     *
     * @param id 数据集版本 ID
     * @return 发布后的版本
     */
    @Transactional
    public Dataset release(Long id) {
        Dataset dataset = requireDataset(id);
        if (dataset.getStatus() != DatasetStatus.AVAILABLE) {
            throw new BizException(ErrorCode.DATASET_VERSION_STATE, "仅可用版本允许发布");
        }
        if (dataset.getReleaseStatus() == DatasetReleaseStatus.WITHDRAWN
                || dataset.getReleaseStatus() == DatasetReleaseStatus.ARCHIVED) {
            throw new BizException(ErrorCode.DATASET_VERSION_STATE, "撤回/归档版本不可发布");
        }
        if (dataset.getReleaseStatus() != DatasetReleaseStatus.RELEASED) {
            dataset.setReleaseStatus(DatasetReleaseStatus.RELEASED);
            dataset.setReleasedAt(java.time.OffsetDateTime.now());
            datasetRepository.update(dataset);
        }
        return dataset;
    }

    /**
     * 撤回已发布版本；撤回后不可再被新训练任务使用。
     *
     * @param id     数据集版本 ID
     * @param reason 撤回原因
     * @return 撤回后的版本
     */
    @Transactional
    public Dataset withdraw(Long id, String reason) {
        Dataset dataset = requireDataset(id);
        if (dataset.getReleaseStatus() != DatasetReleaseStatus.RELEASED) {
            throw new BizException(ErrorCode.DATASET_VERSION_STATE, "仅已发布版本允许撤回");
        }
        dataset.setReleaseStatus(DatasetReleaseStatus.WITHDRAWN);
        dataset.setWithdrawnAt(java.time.OffsetDateTime.now());
        dataset.setWithdrawnReason(reason == null || reason.isBlank() ? "withdrawn by user" : reason);
        datasetRepository.update(dataset);
        return dataset;
    }

    /**
     * 恢复已撤回版本。
     *
     * @param id 数据集版本 ID
     * @return 恢复后的版本
     */
    @Transactional
    public Dataset restore(Long id) {
        Dataset dataset = requireDataset(id);
        if (dataset.getReleaseStatus() != DatasetReleaseStatus.WITHDRAWN) {
            throw new BizException(ErrorCode.DATASET_VERSION_STATE, "仅已撤回版本允许恢复");
        }
        if (dataset.getStatus() != DatasetStatus.AVAILABLE) {
            throw new BizException(ErrorCode.DATASET_VERSION_STATE, "仅可用版本允许恢复");
        }
        dataset.setReleaseStatus(DatasetReleaseStatus.RELEASED);
        dataset.setReleasedAt(java.time.OffsetDateTime.now());
        dataset.setWithdrawnAt(null);
        dataset.setWithdrawnReason(null);
        datasetRepository.update(dataset);
        return dataset;
    }

    /** 标签列表 → JSON；空列表存 null。 */
    private String tagsJson(java.util.List<String> tags) {
        if (tags == null || tags.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(tags.stream()
                    .filter(tag -> tag != null && !tag.isBlank())
                    .map(String::trim).distinct().toList());
        } catch (Exception ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, "标签格式非法");
        }
    }

    /** 解析或创建逻辑资产，并校验用途一致性。 */
    private DatasetAsset resolveAsset(DatasetCreateCmd cmd) {
        DatasetAsset existing = assetRepository.findByName(cmd.name()).orElse(null);
        if (existing != null) {
            if (cmd.purpose() != null && existing.getPurpose() != null
                    && cmd.purpose() != existing.getPurpose()) {
                throw new BizException(ErrorCode.INVALID_PARAM,
                        "同名资产用途不一致: " + existing.getPurpose().wire());
            }
            if (existing.getPurpose() == null && cmd.purpose() != null) {
                existing.setPurpose(cmd.purpose());
                assetRepository.update(existing);
            }
            if (cmd.displayName() != null && !cmd.displayName().isBlank()) {
                existing.setDisplayName(cmd.displayName());
                assetRepository.update(existing);
            }
            if (cmd.visibility() != null && !cmd.visibility().isBlank()) {
                if (!cmd.name().startsWith(cmd.visibility() + "-")) {
                    throw new BizException(ErrorCode.INVALID_PARAM,
                            "可见性与名称前缀不一致: expected " + cmd.visibility() + "-");
                }
                existing.setAccessLevel("public".equals(cmd.visibility()) ? "public" : "internal");
                assetRepository.update(existing);
            }
            return existing;
        }
        if (cmd.purpose() != null) {
            DatasetAssetName.validate(cmd.name(), cmd.purpose());
        }
        DatasetAsset asset = new DatasetAsset();
        asset.setName(cmd.name());
        asset.setDisplayName(cmd.displayName());
        asset.setPurpose(cmd.purpose());
        asset.setDescription(cmd.description());
        asset.setAccessLevel("internal");
        asset.setStatus("active");
        String visibility = cmd.visibility();
        if (visibility == null || visibility.isBlank()) {
            visibility = cmd.name().startsWith("public-") ? "public" : "internal";
        }
        if (!cmd.name().startsWith(visibility + "-")) {
            throw new BizException(ErrorCode.INVALID_PARAM,
                    "可见性与名称前缀不一致: expected " + visibility + "-");
        }
        asset.setAccessLevel("public".equals(visibility) ? "public" : "internal");
        return assetRepository.save(asset);
    }

    /**
     * 软删除数据集；若删除的是最新版本，则把剩余最高版本提升为最新。
     *
     * @param id 数据集 ID
     * @throws BizException 不存在返回 40400
     */
    @Transactional
    public void delete(Long id) {
        Dataset dataset = requireDataset(id);
        referenceGuard.assertNotReferenced(id);
        boolean wasLatest = Boolean.TRUE.equals(dataset.getIsLatest());
        datasetRepository.softDelete(id);
        if (wasLatest) {
            datasetRepository.findVersions(dataset.getName()).stream().findFirst().ifPresent(prev -> {
                prev.setIsLatest(true);
                datasetRepository.update(prev);
            });
        }
    }

    /** 加载数据集，不存在则抛 40400。 */
    private Dataset requireDataset(Long id) {
        return datasetRepository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.DATASET_NOT_FOUND, "数据集不存在"));
    }
}
