/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.domain.repository;

import com.maas.admin.domain.entity.SystemSetting;

import java.util.List;
import java.util.Optional;

/**
 * 系统设置仓储端口。
 *
 * <p>分层：domain 定义接口，infrastructure 实现。</p>
 */
public interface SystemSettingRepository {

    /** 列出租户全部设置。 */
    List<SystemSetting> listByTenant(long tenantId);

    /** 按键查询。 */
    Optional<SystemSetting> findByKey(long tenantId, String key);

    /** 新增或更新。 */
    void upsert(SystemSetting setting);
}
