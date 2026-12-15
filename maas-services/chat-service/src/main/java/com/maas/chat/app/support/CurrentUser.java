/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.app.support;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.web.security.UserContext;

/** 当前用户解析（网关注入头）。 */
public final class CurrentUser {

    private static volatile UserIdResolver resolver;

    private CurrentUser() {
    }

    /** 绑定用户 ID 解析器（由 ChatIdentityService 启动时调用）。 */
    public static void bind(UserIdResolver value) {
        resolver = value;
    }

    /**
     * 获取当前用户 ID。
     *
     * @return 用户 ID
     * @throws BizException 未认证/用户 ID 非法
     */
    public static long requireUserId() {
        UserIdResolver current = resolver;
        if (current != null) {
            return current.currentUserId();
        }
        UserContext context = UserContext.get();
        if (context == null || context.getUserId() == null || context.getUserId().isBlank()) {
            throw new BizException(ErrorCode.UNAUTHORIZED, "未认证");
        }
        try {
            return Long.parseLong(context.getUserId());
        } catch (NumberFormatException ex) {
            throw new BizException(ErrorCode.UNAUTHORIZED, "用户标识非法");
        }
    }

    /** 用户 ID 解析器。 */
    public interface UserIdResolver {
        long currentUserId();
    }
}
