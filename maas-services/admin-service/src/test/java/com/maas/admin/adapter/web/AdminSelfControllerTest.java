/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.adapter.web;

import com.maas.admin.adapter.web.dto.ChangePasswordRequest;
import com.maas.admin.app.service.UserService;
import com.maas.common.web.security.UserContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/**
 * 自助改密接口测试：确认使用用户名而不是数字用户 ID。
 */
class AdminSelfControllerTest {

    /** 清理线程上下文，避免测试间污染。 */
    @AfterEach
    void clearContext() {
        UserContext.clear();
    }

    @Test
    @DisplayName("修改密码使用用户名而不是 X-User-Id")
    void changePasswordUsesUsername() {
        UserService userService = mock(UserService.class);
        AdminSelfController controller = new AdminSelfController(userService);
        UserContext.set(new UserContext("123456789", "alice", "USER", 0L));

        controller.changePassword(new ChangePasswordRequest("oldpass1", "newpass2"));

        verify(userService).changePassword("alice", "oldpass1", "newpass2");
    }
}
