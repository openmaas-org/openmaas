/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.assistant.infrastructure.persistence.converter;

import com.maas.assistant.domain.entity.ContextSnapshot;
import com.maas.assistant.infrastructure.persistence.po.ContextSnapshotPO;

/**
 * 上下文快照实体 ↔ PO 转换器。
 *
 * <p>分层：infrastructure。</p>
 */
public final class ContextSnapshotConverter {

    private ContextSnapshotConverter() {
    }

    /**
     * 领域实体 → PO。
     *
     * @param snapshot 领域实体
     * @return 持久化对象；snapshot 为空返回 null
     */
    public static ContextSnapshotPO toPo(ContextSnapshot snapshot) {
        if (snapshot == null) {
            return null;
        }
        ContextSnapshotPO po = new ContextSnapshotPO();
        po.setId(snapshot.getId());
        po.setTenantId(snapshot.getTenantId());
        po.setConversationId(snapshot.getConversationId());
        po.setPage(snapshot.getPage());
        po.setContextJson(snapshot.getContextJson());
        po.setCreatedAt(snapshot.getCreatedAt());
        return po;
    }
}
