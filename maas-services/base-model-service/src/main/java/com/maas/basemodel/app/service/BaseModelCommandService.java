/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.app.service;

import com.maas.basemodel.app.dto.BaseModelCreateCmd;
import com.maas.basemodel.app.dto.BaseModelUpdateCmd;
import com.maas.basemodel.domain.entity.BaseModel;
import com.maas.basemodel.domain.repository.BaseModelRepository;
import com.maas.basemodel.domain.repository.ModelPullTaskRepository;
import com.maas.basemodel.domain.vo.ModelStatus;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 基模写服务（app 层）。
 *
 * <p>分层：app。负责事务边界与流程编排；原子业务规则内聚在 {@link BaseModel}。</p>
 */
@Service
public class BaseModelCommandService {

    private final BaseModelRepository baseModelRepository;
    private final ModelPullTaskRepository pullTaskRepository;
    private final ModelMetadataExtractor metadataExtractor;

    public BaseModelCommandService(BaseModelRepository baseModelRepository,
                                   ModelPullTaskRepository pullTaskRepository,
                                   ModelMetadataExtractor metadataExtractor) {
        this.baseModelRepository = baseModelRepository;
        this.pullTaskRepository = pullTaskRepository;
        this.metadataExtractor = metadataExtractor;
    }

    /**
     * 从 config.json 自动提取并填充估算元数据（仅填空字段）。
     *
     * @param id 基模 ID
     * @return 更新后的基模
     * @throws BizException 基模不存在 40400
     */
    @Transactional
    public BaseModel extractMeta(Long id) {
        BaseModel model = requireModel(id);
        if (metadataExtractor.enrich(model)) {
            baseModelRepository.update(model);
        }
        return model;
    }

    /**
     * 注册基模。
     *
     * @param cmd 注册命令
     * @return 新建基模（status=registered）
     * @throws BizException 同名同权重格式已存在时返回 40901
     */
    @Transactional
    public BaseModel create(BaseModelCreateCmd cmd) {
        boolean external = cmd.sourceRepoId() != null && !cmd.sourceRepoId().isBlank();
        if (!external) {
            baseModelRepository.findByNameAndWeightFormat(cmd.name(), cmd.weightFormat())
                    .ifPresent(existing -> {
                        throw new BizException(ErrorCode.BASE_MODEL_DUPLICATE);
                    });
        } else {
            String source = cmd.source() == null || cmd.source().isBlank() ? "hf" : cmd.source();
            String revision = cmd.sourceRevision() == null || cmd.sourceRevision().isBlank()
                    ? "main" : cmd.sourceRevision();
            baseModelRepository.findBySource(source, cmd.sourceRepoId(), revision)
                    .ifPresent(existing -> {
                        throw new BizException(ErrorCode.BASE_MODEL_DUPLICATE);
                    });
        }
        return baseModelRepository.save(toEntity(cmd));
    }

    /**
     * 更新基模描述性字段；null 字段保持原值。
     *
     * @param id  基模 ID
     * @param cmd 更新命令
     * @return 更新后的基模
     * @throws BizException 基模不存在返回 40400
     */
    @Transactional
    public BaseModel update(Long id, BaseModelUpdateCmd cmd) {
        BaseModel model = requireModel(id);
        model.updateBasic(
                pick(cmd.name(), model.getName()),
                pick(cmd.family(), model.getFamily()),
                pick(cmd.provider(), model.getProvider()),
                pick(cmd.parameterScale(), model.getParameterScale()),
                pick(cmd.parameterCount(), model.getParameterCount()),
                pick(cmd.licenseType(), model.getLicenseType()),
                pick(cmd.licenseCommercialOk(), model.getLicenseCommercialOk()),
                pick(cmd.contextLength(), model.getContextLength()),
                pick(cmd.tokenizer(), model.getTokenizer()),
                pick(cmd.modality(), model.getModality()),
                pick(cmd.taskType(), model.getTaskType()),
                pick(cmd.chatTemplate(), model.getChatTemplate()),
                pick(cmd.tags(), model.getTags()),
                pick(cmd.description(), model.getDescription()));
        model.setNumLayers(pick(cmd.numLayers(), model.getNumLayers()));
        model.setNumKvHeads(pick(cmd.numKvHeads(), model.getNumKvHeads()));
        model.setHeadDim(pick(cmd.headDim(), model.getHeadDim()));
        model.setHiddenSize(pick(cmd.hiddenSize(), model.getHiddenSize()));
        baseModelRepository.update(model);
        return model;
    }

    /**
     * 软删除基模；存在进行中拉取任务时拒绝。
     *
     * @param id 基模 ID
     * @throws BizException 基模不存在 40400；存在进行中任务 40902
     */
    @Transactional
    public void delete(Long id) {
        requireModel(id);
        pullTaskRepository.findActiveByBaseModelId(id).ifPresent(task -> {
            throw new BizException(ErrorCode.PULL_TASK_ACTIVE, "存在进行中的拉取任务，无法删除");
        });
        baseModelRepository.softDelete(id);
    }

    /** 加载基模，不存在则抛 40400。 */
    private BaseModel requireModel(Long id) {
        return baseModelRepository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.BASE_MODEL_NOT_FOUND, "基模不存在"));
    }

    /** null 时回落到原值。 */
    private <T> T pick(T candidate, T current) {
        return candidate != null ? candidate : current;
    }

    /** 命令 → 领域对象。 */
    private BaseModel toEntity(BaseModelCreateCmd cmd) {
        BaseModel model = new BaseModel();
        model.setName(cmd.name());
        model.setFamily(cmd.family());
        model.setProvider(cmd.provider());
        model.setParameterScale(cmd.parameterScale());
        model.setParameterCount(cmd.parameterCount());
        model.setLicenseType(cmd.licenseType());
        model.setLicenseCommercialOk(Boolean.TRUE.equals(cmd.licenseCommercialOk()));
        model.setContextLength(cmd.contextLength());
        model.setNumLayers(cmd.numLayers());
        model.setNumKvHeads(cmd.numKvHeads());
        model.setHeadDim(cmd.headDim());
        model.setHiddenSize(cmd.hiddenSize());
        model.setTokenizer(cmd.tokenizer());
        model.setChatTemplate(cmd.chatTemplate());
        model.setQuantFormat(cmd.quantFormat());
        model.setQuantBits(cmd.quantBits());
        model.setSizeBytes(cmd.sizeBytes());
        model.setWeightFormat(cmd.weightFormat());
        model.setSource(cmd.source() == null || cmd.source().isBlank() ? "hf" : cmd.source());
        model.setSourceRepoId(cmd.sourceRepoId());
        model.setSourceRevision(cmd.sourceRepoId() == null || cmd.sourceRepoId().isBlank()
                ? cmd.sourceRevision()
                : (cmd.sourceRevision() == null || cmd.sourceRevision().isBlank()
                    ? "main" : cmd.sourceRevision().trim()));
        model.setMirrorEndpoint(cmd.mirrorEndpoint());
        model.setModality(cmd.modality() == null || cmd.modality().isBlank()
                ? deriveModality(cmd.taskType()) : cmd.modality().trim().toLowerCase());
        model.setTaskType(cmd.taskType() == null || cmd.taskType().isBlank()
                ? null : cmd.taskType().trim().toLowerCase());
        model.setTags(cmd.tags());
        model.setStatus(ModelStatus.REGISTERED);
        model.setDescription(cmd.description());
        return model;
    }

    /** 由任务类型（HF pipeline_tag）推断模态；无法判断返回 text。 */
    private static String deriveModality(String taskType) {
        if (taskType == null || taskType.isBlank()) {
            return "text";
        }
        String t = taskType.toLowerCase();
        if (t.contains("image-text") || t.contains("text-image") || t.contains("any-to-any")
                || t.contains("vision-language") || t.contains("multimodal")) {
            return "multimodal";
        }
        boolean img = t.contains("image") || t.contains("vision") || t.contains("segmentation")
                || t.contains("detection") || t.contains("depth");
        boolean audio = t.contains("audio") || t.contains("speech") || t.contains("voice")
                || t.contains("asr") || t.contains("tts");
        if (t.contains("video")) {
            return "video";
        }
        if (img && audio) {
            return "multimodal";
        }
        if (audio) {
            return "audio";
        }
        if (img) {
            return "image";
        }
        return "text";
    }
}
