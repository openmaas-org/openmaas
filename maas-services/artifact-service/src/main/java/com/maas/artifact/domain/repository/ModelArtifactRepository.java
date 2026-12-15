/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.artifact.domain.repository;

import com.maas.artifact.domain.entity.ModelArtifact;
import com.maas.artifact.domain.vo.ArtifactQuery;
import com.maas.common.core.result.PageResult;

import java.util.Optional;

/**
 * 制品仓储端口。
 *
 * <p>分层：domain 定义接口，infrastructure 用 MyBatis-Plus 实现。</p>
 */
public interface ModelArtifactRepository {

    /**
     * 按 ID 查询。
     *
     * @param id 制品 ID
     * @return 制品，可空
     */
    Optional<ModelArtifact> findById(Long id);

    /**
     * 制品名是否已存在（同租户，未删除）。
     *
     * @param name 制品名
     * @return 存在返回 true
     */
    boolean existsByName(String name);

    /**
     * 新增并回填 ID。
     *
     * @param artifact 制品
     * @return 持久化后的制品
     */
    ModelArtifact save(ModelArtifact artifact);

    /**
     * 更新。
     *
     * @param artifact 制品
     */
    void update(ModelArtifact artifact);

    /**
     * 分页查询。
     *
     * @param query 查询条件
     * @param page  页码，1-based
     * @param size  每页条数
     * @return 分页结果
     */
    PageResult<ModelArtifact> page(ArtifactQuery query, long page, long size);

    /**
     * 查询超过保留期的成功训练制品（仅 DEV、training、未删除）。
     *
     * @param cutoff 截止时间
     * @return 候选制品
     */
    java.util.List<ModelArtifact> findTrainingRetentionCandidates(java.time.OffsetDateTime cutoff);

    /**
     * 是否存在子制品（有子制品时禁止自动删除父制品）。
     *
     * @param id 制品 ID
     * @return 存在返回 true
     */
    boolean hasChildren(Long id);

    /**
     * 软删除制品。
     *
     * @param id 制品 ID
     */
    void delete(Long id);
}
