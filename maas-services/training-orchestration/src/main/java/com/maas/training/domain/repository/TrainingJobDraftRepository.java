/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.domain.repository;

import java.time.OffsetDateTime;
import java.util.Optional;

/**
 * 训练创建向导草稿仓储端口（服务端，跨端同步）。
 *
 * <p>分层：domain 定义接口，infrastructure 实现。</p>
 */
public interface TrainingJobDraftRepository {

    /**
     * 草稿内容。
     *
     * @param payload   向导表单 JSON
     * @param updatedAt 更新时间
     */
    record Draft(String payload, OffsetDateTime updatedAt) {
    }

    /**
     * 查询某人当前草稿。
     *
     * @param ownerId 所有者（用户 ID）
     * @return 草稿，可空
     */
    Optional<Draft> findByOwner(String ownerId);

    /**
     * 保存/覆盖草稿（每人一份）。
     *
     * @param ownerId 所有者
     * @param payload 向导表单 JSON
     */
    void save(String ownerId, String payload);

    /**
     * 删除某人草稿。
     *
     * @param ownerId 所有者
     */
    void deleteByOwner(String ownerId);
}
