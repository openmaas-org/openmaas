/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.domain.repository;

import com.maas.serving.domain.entity.ImageGenTaskSource;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/** 图像生成任务来源仓储。 */
public interface ImageGenTaskSourceRepository {

    /** 按任务查询来源。 */
    Optional<ImageGenTaskSource> findById(Long taskId);

    /** 批量按任务查询来源。 */
    List<ImageGenTaskSource> findByIds(Collection<Long> taskIds);

    /** 保存来源。 */
    ImageGenTaskSource save(ImageGenTaskSource source);

    /** 更新来源。 */
    void update(ImageGenTaskSource source);

    /** 删除来源元数据。 */
    void deleteById(Long taskId);
}
