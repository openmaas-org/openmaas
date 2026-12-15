/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.infrastructure.persistence.converter;

import com.maas.serving.domain.entity.ImageGenTaskSource;
import com.maas.serving.infrastructure.persistence.po.ImageGenTaskSourcePO;

/** 图像生成任务来源 PO ↔ domain 转换。 */
public final class ImageGenTaskSourceConverter {

    private ImageGenTaskSourceConverter() {
    }

    /** PO → domain。 */
    public static ImageGenTaskSource toDomain(ImageGenTaskSourcePO po) {
        if (po == null) {
            return null;
        }
        ImageGenTaskSource source = new ImageGenTaskSource();
        source.setTaskId(po.getTaskId());
        source.setTenantId(po.getTenantId());
        source.setSourceUrl(po.getSourceUrl());
        source.setSourceDomain(po.getSourceDomain());
        source.setSourceTitle(po.getSourceTitle());
        source.setComparisonBucket(po.getComparisonBucket());
        source.setComparisonKey(po.getComparisonKey());
        source.setComparisonContentType(po.getComparisonContentType());
        source.setComparisonChecksum(po.getComparisonChecksum());
        source.setComparisonSizeBytes(po.getComparisonSizeBytes());
        source.setComparisonWidth(po.getComparisonWidth());
        source.setComparisonHeight(po.getComparisonHeight());
        source.setComparisonStatus(po.getComparisonStatus() == null ? ImageGenTaskSource.STATUS_NONE : po.getComparisonStatus());
        source.setErrorMessage(po.getErrorMessage());
        source.setComparisonFetchedAt(po.getComparisonFetchedAt());
        source.setCreatedAt(po.getCreatedAt());
        source.setUpdatedAt(po.getUpdatedAt());
        return source;
    }

    /** domain → PO。 */
    public static ImageGenTaskSourcePO toPO(ImageGenTaskSource source) {
        if (source == null) {
            return null;
        }
        ImageGenTaskSourcePO po = new ImageGenTaskSourcePO();
        po.setTaskId(source.getTaskId());
        po.setTenantId(source.getTenantId());
        po.setSourceUrl(source.getSourceUrl());
        po.setSourceDomain(source.getSourceDomain());
        po.setSourceTitle(source.getSourceTitle());
        po.setComparisonBucket(source.getComparisonBucket());
        po.setComparisonKey(source.getComparisonKey());
        po.setComparisonContentType(source.getComparisonContentType());
        po.setComparisonChecksum(source.getComparisonChecksum());
        po.setComparisonSizeBytes(source.getComparisonSizeBytes());
        po.setComparisonWidth(source.getComparisonWidth());
        po.setComparisonHeight(source.getComparisonHeight());
        po.setComparisonStatus(source.getComparisonStatus());
        po.setErrorMessage(source.getErrorMessage());
        po.setComparisonFetchedAt(source.getComparisonFetchedAt());
        po.setCreatedAt(source.getCreatedAt());
        po.setUpdatedAt(source.getUpdatedAt());
        return po;
    }
}
