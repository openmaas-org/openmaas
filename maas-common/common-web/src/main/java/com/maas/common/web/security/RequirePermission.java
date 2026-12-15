/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.common.web.security;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 接口/类所需权限（模块 + 操作）。
 *
 * <p>分层：common-web。仅在权限拦截开关开启（网关注入 `X-Permission-Enabled:true`）时生效；
 * 平台管理员始终放行。</p>
 */
@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
public @interface RequirePermission {

    /** 模块，如 training/inference/gpu/assistant。 */
    String module();

    /** 操作，如 create/read/call。 */
    String action();
}
