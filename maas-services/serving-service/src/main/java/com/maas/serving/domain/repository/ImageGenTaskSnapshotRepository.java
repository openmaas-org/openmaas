/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.domain.repository;

import com.maas.serving.domain.entity.ImageGenTaskSnapshot;

import java.util.List;
import java.util.Optional;

/**
 * 图像生成过程快照仓储。
 *
 * <p>分层：domain。</p>
 */
public interface ImageGenTaskSnapshotRepository {

    /** 保存快照；同一任务同一步重复上报时返回已有记录。 */
    ImageGenTaskSnapshot saveIfAbsent(ImageGenTaskSnapshot snapshot);

    /** 按任务查询全部快照，按步数升序。 */
    List<ImageGenTaskSnapshot> findByTaskId(Long taskId);

    /** 按任务 + 快照 ID 查询。 */
    Optional<ImageGenTaskSnapshot> findById(Long taskId, Long snapshotId);

    /** 删除任务的全部快照元数据。 */
    void deleteByTaskId(Long taskId);
}
