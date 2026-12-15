/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.domain.repository;

import com.maas.node.domain.entity.NodeCommand;

import java.util.Optional;

/**
 * 节点指令仓储端口。
 *
 * <p>分层：domain。</p>
 */
public interface NodeCommandRepository {

    /** 按指令业务标识查询。 */
    Optional<NodeCommand> findByCommandId(String commandId);

    /** 新增。 */
    void save(NodeCommand command);

    /** 更新状态与结果。 */
    void updateStatus(String commandId, String status, String resultJson);
}
