/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.infrastructure.persistence.converter;

import com.maas.admin.domain.entity.SystemSetting;
import com.maas.admin.infrastructure.persistence.po.SystemSettingPO;

/**
 * 系统设置实体 ↔ PO 转换器。
 *
 * <p>分层：infrastructure。</p>
 */
public final class SystemSettingConverter {

    private SystemSettingConverter() {
    }

    /** PO → 领域实体。 */
    public static SystemSetting toDomain(SystemSettingPO po) {
        if (po == null) {
            return null;
        }
        SystemSetting setting = new SystemSetting();
        setting.setId(po.getId());
        setting.setTenantId(po.getTenantId());
        setting.setConfigKey(po.getConfigKey());
        setting.setConfigValue(po.getConfigValue());
        setting.setEncrypted(po.getEncrypted());
        setting.setUpdatedAt(po.getUpdatedAt());
        return setting;
    }

    /** 领域实体 → PO。 */
    public static SystemSettingPO toPo(SystemSetting setting) {
        if (setting == null) {
            return null;
        }
        SystemSettingPO po = new SystemSettingPO();
        po.setId(setting.getId());
        po.setTenantId(setting.getTenantId());
        po.setConfigKey(setting.getConfigKey());
        po.setConfigValue(setting.getConfigValue());
        po.setEncrypted(setting.getEncrypted());
        po.setUpdatedAt(setting.getUpdatedAt());
        return po;
    }
}
