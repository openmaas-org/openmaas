/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.port;

import com.maas.image.app.service.BuildDispatchPolicy;

import java.util.List;

/** 在线节点目录（app 端口）：供构建调度判定“原生是否可用”及算力权重。 */
public interface NodeCatalog {

    /**
     * 在线节点列表（含厂商/架构/算力权重）。
     *
     * <p>实现不可用时应返回空列表（调用方据此降级为“允许仿真兜底”，避免构建被堵死）。</p>
     *
     * @return 在线节点（可能为空）
     */
    List<BuildDispatchPolicy.NodeInfo> onlineNodes();
}
