/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.domain.vo;

/** 数据集收尾扫描任务事件。 */
public enum DatasetScanEvent {
    SUBMIT,
    ACCEPT,
    PROGRESS,
    COMPLETE,
    FAIL,
    CANCEL,
    RETRY,
    RETRY_EXHAUSTED
}
