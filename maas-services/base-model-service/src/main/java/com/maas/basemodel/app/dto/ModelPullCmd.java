/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.app.dto;

import java.util.List;

/**
 * 触发拉取命令（app 层；null/空字段回落基模注册值）。
 *
 * @param source          来源: hf/modelscope
 * @param repoId          仓库 ID
 * @param revision        版本/commit
 * @param files           包含文件通配模式
 * @param excludePatterns 排除文件通配模式
 * @param endpoint        来源端点覆盖，可空
 * @param secretRef       Token 的 Secret 引用名
 * @param timeoutSeconds  任务总超时秒数
 * @param pullerNodeId     指定拉取器节点 ID（空=自动分配）
 */
public record ModelPullCmd(
        String source,
        String repoId,
        String revision,
        List<String> files,
        List<String> excludePatterns,
        String endpoint,
        String secretRef,
        Integer timeoutSeconds,
        String pullerNodeId) {
}
