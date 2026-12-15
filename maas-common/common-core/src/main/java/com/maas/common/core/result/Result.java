/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.common.core.result;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.trace.TraceIdHolder;

/**
 * 统一响应体。
 *
 * <p>分层：common-core —— 仅依赖 JDK，可被 adapter 层直接返回。</p>
 * <p>字段：{@code code=0} 表示成功；失败时 {@code data} 为 null，{@code message} 为中文提示。</p>
 *
 * @param code    业务错误码，0 成功
 * @param message 提示信息
 * @param data    业务数据，可空
 * @param traceId 链路追踪 ID，来自 {@link TraceIdHolder}
 * @param <T>     业务数据类型
 */
public record Result<T>(int code, String message, T data, String traceId) {

    /**
     * 成功响应（带数据）。
     *
     * @param data 业务数据
     * @return 成功结果
     */
    public static <T> Result<T> ok(T data) {
        return new Result<>(ErrorCode.OK.code(), ErrorCode.OK.message(), data, TraceIdHolder.get());
    }

    /**
     * 成功响应（无数据）。
     *
     * @return 成功结果
     */
    public static Result<Void> ok() {
        return ok(null);
    }

    /**
     * 失败响应，使用错误码默认提示。
     *
     * @param errorCode 业务错误码
     * @return 失败结果
     */
    public static <T> Result<T> fail(ErrorCode errorCode) {
        return fail(errorCode, errorCode.message());
    }

    /**
     * 失败响应，自定义提示。
     *
     * @param errorCode 业务错误码
     * @param message   自定义提示
     * @return 失败结果
     */
    public static <T> Result<T> fail(ErrorCode errorCode, String message) {
        return new Result<>(errorCode.code(), message, null, TraceIdHolder.get());
    }
}
