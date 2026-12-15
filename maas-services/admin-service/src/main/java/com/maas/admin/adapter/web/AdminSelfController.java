/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.adapter.web;

import com.maas.admin.adapter.web.dto.ChangePasswordRequest;
import com.maas.admin.app.service.UserService;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.result.Result;
import com.maas.common.web.security.UserContext;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 当前用户自助接口（修改密码；无需管理角色）。
 *
 * <p>分层：adapter/web。</p>
 */
@Tag(name = "管理-当前用户")
@RestController
@RequestMapping("/api/v1/admin/me")
public class AdminSelfController {

    private final UserService userService;

    public AdminSelfController(UserService userService) {
        this.userService = userService;
    }

    /** 修改当前用户密码。 */
    @Operation(summary = "修改密码")
    @PostMapping("/password")
    public Result<Void> changePassword(@Valid @RequestBody ChangePasswordRequest request) {
        UserContext context = UserContext.get();
        if (context == null || context.getUserId() == null) {
            throw new BizException(ErrorCode.FORBIDDEN, "未登录");
        }
        userService.changePassword(context.getUsername(), request.oldPassword(), request.newPassword());
        return Result.ok();
    }
}
