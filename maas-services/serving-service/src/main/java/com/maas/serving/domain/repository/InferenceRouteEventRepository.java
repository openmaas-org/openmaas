/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.domain.repository;

import com.maas.serving.domain.entity.InferenceRouteEvent;

import java.util.List;

/**
 * 推理路由事件仓储。
 *
 * <p>分层：domain。</p>
 */
public interface InferenceRouteEventRepository {

    /** 保存事件。 */
    InferenceRouteEvent save(InferenceRouteEvent event);

    /** 查询路由事件（倒序）。 */
    List<InferenceRouteEvent> list(Long tenantId, Long routeId, int limit);
}
