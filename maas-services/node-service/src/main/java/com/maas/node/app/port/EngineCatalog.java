/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.app.port;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.List;

/**
 * 引擎清单目录（读取 engines.yaml，供管理面解析与选择）。
 *
 * <p>分层：app/port，infrastructure 提供实现。清单为“数据”，节点不消费（ADR-0006）。</p>
 */
public interface EngineCatalog {

    /**
     * 全部引擎条目（按清单顺序）。
     *
     * @return 引擎 JsonNode 列表；未加载时为空列表
     */
    List<JsonNode> engines();

    /**
     * 清单是否需要随版本校验的结构版本（schema_version）。
     *
     * @return 已加载清单的 schema_version；未加载为 null
     */
    String schemaVersion();
}
