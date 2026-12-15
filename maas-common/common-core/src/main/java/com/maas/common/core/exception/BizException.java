/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.common.core.exception;

import com.maas.common.core.error.ErrorCode;

/**
 * 业务异常。
 *
 * <p>分层：common-core。用于表达可预期的业务失败（参数、冲突、状态非法等），
 * 由 common-web 的全局异常处理器统一转换为 {@code Result} 与对应 HTTP 状态码。</p>
 */
public class BizException extends RuntimeException {

    /** 关联的业务错误码。 */
    private final ErrorCode errorCode;

    /**
     * 使用错误码默认提示构造。
     *
     * @param errorCode 业务错误码
     */
    public BizException(ErrorCode errorCode) {
        this(errorCode, errorCode.message());
    }

    /**
     * 使用自定义提示构造。
     *
     * @param errorCode 业务错误码
     * @param message   自定义提示
     */
    public BizException(ErrorCode errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    /** 返回业务错误码。 */
    public ErrorCode getErrorCode() {
        return errorCode;
    }
}
