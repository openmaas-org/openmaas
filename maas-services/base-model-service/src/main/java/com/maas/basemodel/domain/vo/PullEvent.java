/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.domain.vo;

/** 拉取任务事件（ADR-0013 命名规范）。 */
public enum PullEvent {

    /** 提交（创建/重试受理）。 */
    SUBMIT,

    /** puller 受理。 */
    ACCEPT,

    /** 进度上报。 */
    PROGRESS,

    /** 完成。 */
    COMPLETE,

    /** 失败。 */
    FAIL,

    /** 取消。 */
    CANCEL,

    /** 暂停（保留断点续传）。 */
    PAUSE,

    /** 恢复（从断点续传）。 */
    RESUME,

    /** 重试。 */
    RETRY,

    /** 重试耗尽放弃。 */
    RETRY_EXHAUSTED
}
