/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.assistant.domain.repository;

import com.maas.assistant.domain.entity.ContextSnapshot;

/**
 * 上下文快照仓储端口。
 *
 * <p>分层：domain 定义接口，infrastructure 用 MyBatis-Plus 实现。</p>
 */
public interface ContextSnapshotRepository {

    /**
     * 保存上下文快照。
     *
     * @param snapshot 快照
     * @return 持久化后的快照
     */
    ContextSnapshot save(ContextSnapshot snapshot);
}
