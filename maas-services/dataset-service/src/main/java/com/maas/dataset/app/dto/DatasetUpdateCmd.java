/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.app.dto;

import com.maas.dataset.domain.vo.DatasetPurpose;

/**
 * 数据集更新命令（app 层，仅描述性字段；null 表示不修改）。
 *
 * @param description  描述
 * @param modality     模态
 * @param schemaJson   字段 schema（JSON 字符串）
 * @param purpose       数据用途，可空
 * @param leakageGroup  泄漏分组，可空
 * @param licenseJson   许可 JSON，可空
 * @param splitJson     split 结构 JSON，可空
 * @param provenanceJson 溯源 JSON，可空
 */
public record DatasetUpdateCmd(String displayName, String description,
                               com.maas.dataset.domain.vo.TaskType taskType,
                               String modality, com.maas.dataset.domain.vo.DataFormat format,
                               String schemaJson, DatasetPurpose purpose, String leakageGroup,
                               String licenseJson, java.util.List<String> tags,
                               String splitJson, String provenanceJson) {
}
