/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.dto;

import com.maas.serving.domain.vo.Engine;
import com.maas.serving.domain.vo.InstanceStatus;

/**
 * 推理实例分页查询（app 层）。
 *
 * @param page    页码
 * @param size    每页
 * @param keyword 名称关键字
 * @param engine  引擎
 * @param status  状态
 */
public record InferencePageQuery(long page, long size, String keyword, Engine engine, InstanceStatus status) {
}
