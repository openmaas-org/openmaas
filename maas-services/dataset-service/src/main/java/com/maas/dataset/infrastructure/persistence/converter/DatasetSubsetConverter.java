/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.infrastructure.persistence.converter;

import com.maas.common.core.enums.WireEnums;

import com.maas.dataset.domain.entity.DatasetSubset;
import com.maas.dataset.domain.vo.DatasetSubsetKind;
import com.maas.dataset.domain.vo.DatasetSubsetStatus;
import com.maas.dataset.domain.vo.DatasetSubsetStrategy;
import com.maas.dataset.infrastructure.persistence.po.DatasetSubsetPO;

/** 数据集子集转换。 */
public final class DatasetSubsetConverter {

    private DatasetSubsetConverter() {
    }

    /** PO → 领域。 */
    public static DatasetSubset toDomain(DatasetSubsetPO po) {
        if (po == null) {
            return null;
        }
        DatasetSubset s = new DatasetSubset();
        s.setId(po.getId());
        s.setDatasetId(po.getDatasetId());
        s.setDatasetVersion(po.getDatasetVersion());
        s.setName(po.getName());
        s.setKind(WireEnums.safe(() -> DatasetSubsetKind.fromWire(po.getKind())));
        s.setStrategy(po.getStrategy() == null ? null : WireEnums.safe(() -> DatasetSubsetStrategy.fromWire(po.getStrategy())));
        s.setSelectionJson(po.getSelectionJson());
        s.setRatio(po.getRatio());
        s.setSampleCount(po.getSampleCount());
        s.setFileCount(po.getFileCount());
        s.setSizeBytes(po.getSizeBytes());
        s.setStatus(WireEnums.safe(() -> DatasetSubsetStatus.fromWire(po.getStatus())));
        s.setMaterializedUri(po.getMaterializedUri());
        s.setCreatedAt(po.getCreatedAt());
        s.setUpdatedAt(po.getUpdatedAt());
        s.setVersion(po.getVersion());
        return s;
    }

    /** 领域 → PO。 */
    public static DatasetSubsetPO toPO(DatasetSubset s) {
        DatasetSubsetPO po = new DatasetSubsetPO();
        po.setId(s.getId());
        po.setDatasetId(s.getDatasetId());
        po.setDatasetVersion(s.getDatasetVersion());
        po.setName(s.getName());
        po.setKind(s.getKind() == null ? null : s.getKind().wire());
        po.setStrategy(s.getStrategy() == null ? null : s.getStrategy().wire());
        po.setSelectionJson(s.getSelectionJson());
        po.setRatio(s.getRatio());
        po.setSampleCount(s.getSampleCount());
        po.setFileCount(s.getFileCount());
        po.setSizeBytes(s.getSizeBytes());
        po.setStatus(s.getStatus() == null ? null : s.getStatus().wire());
        po.setMaterializedUri(s.getMaterializedUri());
        po.setVersion(s.getVersion());
        return po;
    }
}
