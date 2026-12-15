/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.domain.vo;

import java.time.OffsetDateTime;

/**
 * 训练作业日志视图。分层：domain。
 *
 * @param time    时间
 * @param level   级别
 * @param message 内容
 */
public record TrainingJobLogView(OffsetDateTime time, String level, String message) {
}
