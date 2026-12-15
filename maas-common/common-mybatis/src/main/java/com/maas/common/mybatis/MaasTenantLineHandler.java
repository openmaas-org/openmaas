/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.common.mybatis;

import com.baomidou.mybatisplus.extension.plugins.handler.TenantLineHandler;
import com.maas.common.core.tenant.TenantContext;
import net.sf.jsqlparser.expression.Expression;
import net.sf.jsqlparser.expression.LongValue;

import java.util.Set;

/**
 * 多租户行级隔离处理器。
 *
 * <p>分层：common-mybatis。为所有带 {@code tenant_id} 的表自动追加租户条件；
 * 全局表（如 tenant）与不带租户列的表需显式忽略。</p>
 */
public class MaasTenantLineHandler implements TenantLineHandler {

    /** 无需租户过滤的全局表（小写比较）。 */
    private static final Set<String> IGNORE_TABLES = Set.of(
            "tenant",
            "base_image",       // 基础镜像：全局共享
            "image_layer",      // 镜像分层：经 profile 间接隔离
            "image_component",  // 镜像构件：经 profile 间接隔离
            "image_feature",    // 镜像特征：经 profile 间接隔离
            "image_inspect_task", // 扫描任务：内部通道，租户在行内
            "image_pull_task");   // 拉取任务：内部通道，租户在行内

    @Override
    public Expression getTenantId() {
        return new LongValue(TenantContext.getTenantId());
    }

    @Override
    public String getTenantIdColumn() {
        return "tenant_id";
    }

    @Override
    public boolean ignoreTable(String tableName) {
        return tableName != null && IGNORE_TABLES.contains(tableName.toLowerCase());
    }
}
