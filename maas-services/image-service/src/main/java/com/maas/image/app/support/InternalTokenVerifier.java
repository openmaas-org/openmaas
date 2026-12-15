/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.support;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** 内部接口令牌校验（空=放行）。 */
@Component
public class InternalTokenVerifier {

    private final String expected;

    public InternalTokenVerifier(@Value("${maas.internal-token:}") String expected) {
        this.expected = expected == null ? "" : expected;
    }

    /**
     * 校验令牌。
     *
     * @param provided 请求头令牌
     * @throws BizException 令牌无效
     */
    public void verify(String provided) {
        if (expected.isBlank()) {
            return;
        }
        if (provided == null || !expected.equals(provided)) {
            throw new BizException(ErrorCode.FORBIDDEN, "内部接口令牌无效");
        }
    }
}
