/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.domain.repository;

import com.maas.serving.domain.entity.ImageGenTaskCondition;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/** 图像生成条件参考图仓储。 */
public interface ImageGenTaskConditionRepository {

    /** 按任务查询。 */
    Optional<ImageGenTaskCondition> findById(Long taskId);

    /** 批量按任务查询。 */
    List<ImageGenTaskCondition> findByIds(Collection<Long> taskIds);

    /** 保存。 */
    ImageGenTaskCondition save(ImageGenTaskCondition condition);

    /** 删除任务条件图元数据。 */
    void deleteByTaskId(Long taskId);
}
