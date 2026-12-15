/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 组件角色聚合（全局，支持筛选）。
 *
 * @param role        角色
 * @param nameZh      中文名
 * @param nameEn      英文名
 * @param description 说明
 * @param total       总数
 * @param running     运行中
 * @param stopped     已停止
 * @param failed      失败
 * @param unknown     未知/离线
 */
@Schema(description = "组件角色聚合")
public record ComponentRoleSummary(
        String role, String nameZh, String nameEn, String description,
        long total, long running, long stopped, long failed, long unknown) {
}
