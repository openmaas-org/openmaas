/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.domain.vo;

/**
 * 推理实例分页查询条件。
 *
 * @param keyword 名称关键字，可空
 * @param engine  引擎，可空
 * @param status  状态，可空
 */
public record InferenceQuery(String keyword, Engine engine, InstanceStatus status) {
}
