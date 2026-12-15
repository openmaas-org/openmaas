/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.domain.vo;

/** 构建任务状态机事件（ADR-0012）。 */
public enum BuildEvent {
    /** 准入通过（PENDING→QUEUED）。 */
    ACCEPT,
    /** 准入拒绝（PENDING→ABANDONED）。 */
    REJECT,
    /** 资源就绪/派发（QUEUED/PENDING→RUNNING）。 */
    RESOURCE_ACQUIRED,
    /** 推送成功（RUNNING→SUCCEEDED）。 */
    PUSH_OK,
    /** 构建/推送失败（RUNNING→FAILED）。 */
    BUILD_FAIL,
    /** 超时/心跳失联（RUNNING→FAILED）。 */
    TIMEOUT,
    /** 取消请求（工作态→CANCELLED）。 */
    CANCEL,
    /** 重试（FAILED→PENDING）。 */
    RETRY,
    /** 重试耗尽（FAILED→ABANDONED）。 */
    RETRY_EXHAUSTED,
    /** 人工复活（ABANDONED→PENDING）。 */
    REVIVE,
    /** 属性变更（同态）。 */
    META_CHANGE
}
