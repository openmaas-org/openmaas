/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.infrastructure.persistence.converter;

import com.maas.serving.domain.entity.ImageGenTaskCondition;
import com.maas.serving.infrastructure.persistence.po.ImageGenTaskConditionPO;

/** 条件图 PO ↔ domain 转换。 */
public final class ImageGenTaskConditionConverter {

    private ImageGenTaskConditionConverter() {
    }

    /** PO → domain。 */
    public static ImageGenTaskCondition toDomain(ImageGenTaskConditionPO po) {
        if (po == null) return null;
        ImageGenTaskCondition c = new ImageGenTaskCondition();
        c.setId(po.getId());
        c.setTenantId(po.getTenantId());
        c.setTaskId(po.getTaskId());
        c.setRole(po.getRole());
        c.setBucket(po.getBucket());
        c.setObjectKey(po.getObjectKey());
        c.setContentType(po.getContentType());
        c.setChecksum(po.getChecksum());
        c.setSizeBytes(po.getSizeBytes());
        c.setWidth(po.getWidth());
        c.setHeight(po.getHeight());
        c.setStatus(po.getStatus());
        c.setErrorMessage(po.getErrorMessage());
        c.setPreprocessVersion(po.getPreprocessVersion());
        c.setCreatedAt(po.getCreatedAt());
        c.setUpdatedAt(po.getUpdatedAt());
        return c;
    }

    /** domain → PO。 */
    public static ImageGenTaskConditionPO toPO(ImageGenTaskCondition c) {
        if (c == null) return null;
        ImageGenTaskConditionPO po = new ImageGenTaskConditionPO();
        po.setId(c.getId());
        po.setTenantId(c.getTenantId());
        po.setTaskId(c.getTaskId());
        po.setRole(c.getRole());
        po.setBucket(c.getBucket());
        po.setObjectKey(c.getObjectKey());
        po.setContentType(c.getContentType());
        po.setChecksum(c.getChecksum());
        po.setSizeBytes(c.getSizeBytes());
        po.setWidth(c.getWidth());
        po.setHeight(c.getHeight());
        po.setStatus(c.getStatus());
        po.setErrorMessage(c.getErrorMessage());
        po.setPreprocessVersion(c.getPreprocessVersion());
        po.setCreatedAt(c.getCreatedAt());
        po.setUpdatedAt(c.getUpdatedAt());
        return po;
    }
}
