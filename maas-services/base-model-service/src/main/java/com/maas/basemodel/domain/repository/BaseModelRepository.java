/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.domain.repository;

import com.maas.basemodel.domain.entity.BaseModel;
import com.maas.basemodel.domain.vo.BaseModelQuery;
import com.maas.common.core.result.PageResult;

import java.util.Optional;

/**
 * 基模仓储端口。
 *
 * <p>分层：domain 定义接口，infrastructure 用 MyBatis-Plus 实现。</p>
 */
public interface BaseModelRepository {

    /**
     * 按 ID 查询未删除的基模。
     *
     * @param id 基模 ID
     * @return 基模，可空
     */
    Optional<BaseModel> findById(Long id);

    /**
     * 按唯一键（名称 + 权重格式）查询，用于注册去重。
     *
     * @param name         名称
     * @param weightFormat 权重格式（可空）
     * @return 基模，可空
     */
    Optional<BaseModel> findByNameAndWeightFormat(String name, String weightFormat);

    /**
     * 按来源 + 仓库 ID 查询，用于外部模型重复检测。
     *
     * @param source       来源
     * @param sourceRepoId 仓库 ID
     * @param revision     版本；空视为 main
     * @return 基模，可空
     */
    Optional<BaseModel> findBySource(String source, String sourceRepoId, String revision);

    /**
     * 新增基模并回填 ID。
     *
     * @param model 基模
     * @return 持久化后的基模
     */
    BaseModel save(BaseModel model);

    /**
     * 更新可变字段（乐观锁）。
     *
     * @param model 基模
     */
    void update(BaseModel model);

    /**
     * 分页查询。
     *
     * @param query 查询条件
     * @param page  页码，1-based
     * @param size  每页条数
     * @return 分页结果
     */
    PageResult<BaseModel> page(BaseModelQuery query, long page, long size);

    /**
     * 软删除。
     *
     * @param id 基模 ID
     */
    void softDelete(Long id);
}
