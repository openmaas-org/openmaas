/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.domain.repository;

import com.maas.node.domain.entity.NodeEvent;

import java.util.List;

/**
 * 节点事件仓储端口。
 *
 * <p>分层：domain。</p>
 */
public interface NodeEventRepository {

    /** 追加事件。 */
    void save(NodeEvent event);

    /** 按节点查询事件（时间倒序）。 */
    List<NodeEvent> listByNode(String nodeId);
}
