/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.infrastructure.persistence.converter;

import com.maas.common.core.enums.WireEnums;
import com.maas.dataset.domain.entity.DatasetAsset;
import com.maas.dataset.domain.vo.DatasetPurpose;
import com.maas.dataset.infrastructure.persistence.po.DatasetAssetPO;

/** 逻辑数据资产 PO/领域转换。 */
public final class DatasetAssetConverter {

    private DatasetAssetConverter() {
    }

    /** PO → 领域。 */
    public static DatasetAsset toDomain(DatasetAssetPO po) {
        if (po == null) {
            return null;
        }
        DatasetAsset asset = new DatasetAsset();
        asset.setId(po.getId());
        asset.setTenantId(po.getTenantId());
        asset.setName(po.getName());
        asset.setDisplayName(po.getDisplayName());
        asset.setPurpose(po.getPurpose() == null ? null
                : WireEnums.safe(() -> DatasetPurpose.fromWire(po.getPurpose())));
        asset.setOwner(po.getOwner());
        asset.setDescription(po.getDescription());
        asset.setAccessLevel(po.getAccessLevel());
        asset.setStatus(po.getStatus());
        return asset;
    }

    /** 领域 → PO。 */
    public static DatasetAssetPO toPO(DatasetAsset asset) {
        DatasetAssetPO po = new DatasetAssetPO();
        po.setId(asset.getId());
        po.setTenantId(asset.getTenantId());
        po.setName(asset.getName());
        po.setDisplayName(asset.getDisplayName());
        po.setPurpose(asset.getPurpose() == null ? null : asset.getPurpose().wire());
        po.setOwner(asset.getOwner());
        po.setDescription(asset.getDescription());
        po.setAccessLevel(asset.getAccessLevel());
        po.setStatus(asset.getStatus());
        return po;
    }
}
