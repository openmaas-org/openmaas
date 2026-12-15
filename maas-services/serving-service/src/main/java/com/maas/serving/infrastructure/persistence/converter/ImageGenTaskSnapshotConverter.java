/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.infrastructure.persistence.converter;

import com.maas.serving.domain.entity.ImageGenTaskSnapshot;
import com.maas.serving.infrastructure.persistence.po.ImageGenTaskSnapshotPO;

/**
 * 图像生成快照 PO ↔ domain 转换。
 *
 * <p>分层：infrastructure。</p>
 */
public final class ImageGenTaskSnapshotConverter {

    private ImageGenTaskSnapshotConverter() {
    }

    /** PO → domain。 */
    public static ImageGenTaskSnapshot toDomain(ImageGenTaskSnapshotPO po) {
        if (po == null) {
            return null;
        }
        ImageGenTaskSnapshot snapshot = new ImageGenTaskSnapshot();
        snapshot.setId(po.getId());
        snapshot.setTenantId(po.getTenantId());
        snapshot.setTaskId(po.getTaskId());
        snapshot.setStep(po.getStep() == null ? 0 : po.getStep());
        snapshot.setTotalSteps(po.getTotalSteps() == null ? 0 : po.getTotalSteps());
        snapshot.setBucket(po.getBucket());
        snapshot.setObjectKey(po.getObjectKey());
        snapshot.setChecksum(po.getChecksum());
        snapshot.setSizeBytes(po.getSizeBytes());
        snapshot.setTriggerType(po.getTriggerType());
        snapshot.setCreatedAt(po.getCreatedAt());
        return snapshot;
    }

    /** domain → PO。 */
    public static ImageGenTaskSnapshotPO toPO(ImageGenTaskSnapshot snapshot) {
        if (snapshot == null) {
            return null;
        }
        ImageGenTaskSnapshotPO po = new ImageGenTaskSnapshotPO();
        po.setId(snapshot.getId());
        po.setTenantId(snapshot.getTenantId());
        po.setTaskId(snapshot.getTaskId());
        po.setStep(snapshot.getStep());
        po.setTotalSteps(snapshot.getTotalSteps());
        po.setBucket(snapshot.getBucket());
        po.setObjectKey(snapshot.getObjectKey());
        po.setChecksum(snapshot.getChecksum());
        po.setSizeBytes(snapshot.getSizeBytes());
        po.setTriggerType(snapshot.getTriggerType());
        po.setCreatedAt(snapshot.getCreatedAt());
        return po;
    }
}
