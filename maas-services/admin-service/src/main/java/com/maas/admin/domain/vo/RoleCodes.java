/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.domain.vo;

import java.util.List;

/**
 * 内置角色码（系统预置）。
 *
 * <p>分层：domain/vo。PLATFORM_ADMIN 为平台级（跨租户），其余为租户内角色；custom 为租户自定义角色集合（非固定码）。</p>
 */
public final class RoleCodes {

    /** 平台管理员（跨租户）。 */
    public static final String PLATFORM_ADMIN = "PLATFORM_ADMIN";
    /** 租户管理员（admin）。 */
    public static final String TENANT_ADMIN = "TENANT_ADMIN";
    /** 训练师。 */
    public static final String TRAINER = "TRAINER";
    /** 只读观察者。 */
    public static final String OBSERVER = "OBSERVER";

    /** 全部内置角色。 */
    public static final List<String> ALL = List.of(PLATFORM_ADMIN, TENANT_ADMIN, TRAINER, OBSERVER);

    private RoleCodes() {
    }
}
