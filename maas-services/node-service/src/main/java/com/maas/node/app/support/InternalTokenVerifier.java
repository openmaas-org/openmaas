/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.app.support;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 内部接口令牌校验（F1）。
 *
 * <p>分层：app/support。未配置令牌（空）时放行（兼容开发）；配置后要求 {@code X-Internal-Token} 匹配。</p>
 */
@Component
public class InternalTokenVerifier {

    private final String expected;

    public InternalTokenVerifier(@Value("${maas.internal-token:}") String expected) {
        this.expected = expected;
    }

    /**
     * 校验内部令牌。
     *
     * @param provided 请求头 X-Internal-Token（可空）
     * @throws BizException 令牌不匹配 403
     */
    public void verify(String provided) {
        if (expected == null || expected.isBlank()) {
            return;
        }
        if (!expected.equals(provided)) {
            throw new BizException(ErrorCode.FORBIDDEN, "内部接口令牌无效");
        }
    }
}
