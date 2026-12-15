/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.domain.vo;

/**
 * 流水线事件类型。
 *
 * <p>分层：domain。</p>
 */
public enum PipelineEventType {

    /** 运行创建。 */
    RUN_CREATED,

    /** 预检完成。 */
    RUN_PREFLIGHTED,

    /** 入队。 */
    RUN_QUEUED,

    /** 开始执行。 */
    RUN_STARTED,

    /** 执行成功。 */
    RUN_SUCCEEDED,

    /** 执行失败。 */
    RUN_FAILED,

    /** 已取消。 */
    RUN_CANCELLED,

    /** 阶段开始。 */
    STAGE_STARTED,

    /** 阶段成功。 */
    STAGE_SUCCEEDED,

    /** 阶段失败。 */
    STAGE_FAILED,

    /** 阶段跳过。 */
    STAGE_SKIPPED,

    /** 阶段取消。 */
    STAGE_CANCELLED,

    /** 重试请求。 */
    RUN_RETRY_REQUESTED
}
