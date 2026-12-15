/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.infrastructure.persistence.converter;

import com.maas.common.core.enums.WireEnums;

import com.maas.basemodel.domain.entity.BaseModel;
import com.maas.basemodel.domain.vo.ModelStatus;
import com.maas.basemodel.infrastructure.persistence.po.BaseModelPO;

/**
 * 基模领域对象与持久化对象互转。
 *
 * <p>分层：infrastructure。避免领域对象感知持久化注解。</p>
 */
public final class BaseModelConverter {

    private BaseModelConverter() {
    }

    /**
     * PO → 领域对象。
     *
     * @param po 持久化对象
     * @return 领域对象，po 为 null 时返回 null
     */
    public static BaseModel toDomain(BaseModelPO po) {
        if (po == null) {
            return null;
        }
        BaseModel model = new BaseModel();
        model.setId(po.getId());
        model.setName(po.getName());
        model.setFamily(po.getFamily());
        model.setProvider(po.getProvider());
        model.setParameterScale(po.getParameterScale());
        model.setParameterCount(po.getParameterCount());
        model.setLicenseType(po.getLicenseType());
        model.setLicenseCommercialOk(po.getLicenseCommercialOk());
        model.setContextLength(po.getContextLength());
        model.setNumLayers(po.getNumLayers());
        model.setNumKvHeads(po.getNumKvHeads());
        model.setHeadDim(po.getHeadDim());
        model.setHiddenSize(po.getHiddenSize());
        model.setTokenizer(po.getTokenizer());
        model.setChatTemplate(po.getChatTemplate());
        model.setQuantFormat(po.getQuantFormat());
        model.setQuantBits(po.getQuantBits());
        model.setWeightFormat(po.getWeightFormat());
        model.setModelUri(po.getModelUri());
        model.setSizeBytes(po.getSizeBytes());
        model.setChecksum(po.getChecksum());
        model.setSource(po.getSource());
        model.setSourceRepoId(po.getSourceRepoId());
        model.setSourceRevision(po.getSourceRevision());
        model.setMirrorEndpoint(po.getMirrorEndpoint());
        model.setModality(po.getModality());
        model.setTaskType(po.getTaskType());
        model.setRequiresProcessor(po.getRequiresProcessor());
        model.setTags(po.getTags());
        model.setStatus(po.getStatus() == null ? null : WireEnums.safe(() -> ModelStatus.fromWire(po.getStatus())));
        model.setDescription(po.getDescription());
        model.setCreatedAt(po.getCreatedAt());
        model.setUpdatedAt(po.getUpdatedAt());
        return model;
    }

    /**
     * 领域对象 → PO。
     *
     * @param model 领域对象
     * @return 持久化对象
     */
    public static BaseModelPO toPO(BaseModel model) {
        BaseModelPO po = new BaseModelPO();
        po.setId(model.getId());
        po.setName(model.getName());
        po.setFamily(model.getFamily());
        po.setProvider(model.getProvider());
        po.setParameterScale(model.getParameterScale());
        po.setParameterCount(model.getParameterCount());
        po.setLicenseType(model.getLicenseType());
        po.setLicenseCommercialOk(model.getLicenseCommercialOk());
        po.setContextLength(model.getContextLength());
        po.setNumLayers(model.getNumLayers());
        po.setNumKvHeads(model.getNumKvHeads());
        po.setHeadDim(model.getHeadDim());
        po.setHiddenSize(model.getHiddenSize());
        po.setTokenizer(model.getTokenizer());
        po.setChatTemplate(model.getChatTemplate());
        po.setQuantFormat(model.getQuantFormat());
        po.setQuantBits(model.getQuantBits());
        po.setWeightFormat(model.getWeightFormat());
        po.setModelUri(model.getModelUri());
        po.setSizeBytes(model.getSizeBytes());
        po.setChecksum(model.getChecksum());
        po.setSource(model.getSource());
        po.setSourceRepoId(model.getSourceRepoId());
        po.setSourceRevision(model.getSourceRevision());
        po.setMirrorEndpoint(model.getMirrorEndpoint());
        po.setModality(model.getModality());
        po.setTaskType(model.getTaskType());
        po.setRequiresProcessor(model.getRequiresProcessor());
        po.setTags(model.getTags());
        po.setStatus(model.getStatus() == null ? null : model.getStatus().wire());
        po.setDescription(model.getDescription());
        return po;
    }
}
