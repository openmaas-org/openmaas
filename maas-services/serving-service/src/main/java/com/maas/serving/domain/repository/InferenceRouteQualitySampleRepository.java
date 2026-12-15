/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.domain.repository;

import com.maas.serving.domain.entity.InferenceRouteQualitySample;

import java.time.OffsetDateTime;

/**
 * 推理路由 judge 抽样仓储。
 *
 * <p>分层：domain。</p>
 */
public interface InferenceRouteQualitySampleRepository {

    /** 保存抽样结果。 */
    InferenceRouteQualitySample save(InferenceRouteQualitySample sample);

    /** 聚合窗口内指定来源的通过/失败数。 */
    Summary summary(Long tenantId, Long routeId, String source, OffsetDateTime since);

    /** 聚合结果。 */
    record Summary(int samples, int failures) {
    }
}
