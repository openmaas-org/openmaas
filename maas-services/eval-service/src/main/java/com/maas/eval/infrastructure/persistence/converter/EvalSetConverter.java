/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.eval.infrastructure.persistence.converter;

import com.maas.eval.domain.entity.EvalSet;
import com.maas.eval.infrastructure.persistence.po.EvalSetPO;

/** 金标集转换。 */
public final class EvalSetConverter {
    private EvalSetConverter() {
    }

    public static EvalSet toDomain(EvalSetPO po) {
        if (po == null) {
            return null;
        }
        EvalSet set = new EvalSet();
        set.setId(po.getId());
        set.setCode(po.getCode());
        set.setName(po.getName());
        set.setTaskType(po.getTaskType());
        set.setVersion(po.getVersion());
        set.setRowCount(po.getRowCount());
        set.setDatasetId(po.getDatasetId());
        set.setStorageUri(po.getStorageUri());
        set.setChecksum(po.getChecksum());
        set.setStatus(po.getStatus());
        set.setCreatedAt(po.getCreatedAt());
        set.setUpdatedAt(po.getUpdatedAt());
        return set;
    }

    public static EvalSetPO toPO(EvalSet set) {
        EvalSetPO po = new EvalSetPO();
        po.setId(set.getId());
        po.setCode(set.getCode());
        po.setName(set.getName());
        po.setTaskType(set.getTaskType());
        po.setVersion(set.getVersion());
        po.setRowCount(set.getRowCount());
        po.setDatasetId(set.getDatasetId());
        po.setStorageUri(set.getStorageUri());
        po.setChecksum(set.getChecksum());
        po.setStatus(set.getStatus());
        return po;
    }
}
