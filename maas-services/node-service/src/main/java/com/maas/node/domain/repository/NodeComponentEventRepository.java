/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.domain.repository;

import com.maas.node.domain.vo.ComponentEvent;

import java.util.List;

/** 组件事件仓储。 */
public interface NodeComponentEventRepository {

    /** 追加事件。 */
    void append(Long tenantId, String componentId, String type, String detail, String actor, String reason);

    /** 按组件查询（倒序）。 */
    List<ComponentEvent> listByComponent(String componentId);
}
