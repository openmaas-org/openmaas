/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.common.gpu;

/** GPU Governor 客户端异常。 */
public class GpuLeaseException extends RuntimeException {

    public GpuLeaseException(String message) {
        super(message);
    }

    public GpuLeaseException(String message, Throwable cause) {
        super(message, cause);
    }
}
