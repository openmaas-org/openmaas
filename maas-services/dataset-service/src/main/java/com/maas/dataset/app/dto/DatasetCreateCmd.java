/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.app.dto;

import com.maas.dataset.domain.vo.DataFormat;
import com.maas.dataset.domain.vo.DatasetPurpose;
import com.maas.dataset.domain.vo.TaskType;

/**
 * 数据集注册命令（app 层）。
 *
 * @param name                  稳定 slug
 * @param displayName           人类可读名称，可空
 * @param taskType              任务类型
 * @param modality              模态
 * @param format                文件格式
 * @param schemaJson            字段 schema（JSON 字符串）
 * @param version               数据版本号，为空默认 1
 * @param labelStudioProjectId  LabelStudio 项目 ID，可空
 * @param annotationStatus      标注状态，可空
 * @param origin                来源（huggingface/modelscope/local/oss）
 * @param sourceRepoId          注册来源仓库 ID（HF/ModelScope org/name），可空
 * @param description           描述
 * @param purpose               数据用途，可空=未分类
 * @param leakageGroup          泄漏分组，可空
 */
public record DatasetCreateCmd(
        String name,
        String displayName,
        TaskType taskType,
        String modality,
        DataFormat format,
        String schemaJson,
        Integer version,
        Long labelStudioProjectId,
        String annotationStatus,
        String origin,
        String sourceRepoId,
        String description,
        DatasetPurpose purpose,
        String leakageGroup,
        String visibility,
        String licenseJson,
        java.util.List<String> tags) {
}
