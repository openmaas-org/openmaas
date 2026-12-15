/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.adapter.web;

import com.maas.admin.adapter.web.dto.VerifyRequest;
import com.maas.admin.adapter.web.dto.VerifyResponse;
import com.maas.admin.app.dto.VerifyResult;
import com.maas.admin.app.service.UserService;
import com.maas.common.core.result.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 内部登录校验接口（供网关注入/校验账号）。
 *
 * <p>分层：adapter/web。仅集群内调用；校验失败返回 {@code data=null}。</p>
 */
@Tag(name = "内部-鉴权")
@RestController
@RequestMapping("/internal/auth")
public class InternalAuthController {

    private final UserService userService;

    public InternalAuthController(UserService userService) {
        this.userService = userService;
    }

    /** 校验用户名密码并返回角色。 */
    @Operation(summary = "内部登录校验")
    @PostMapping("/verify")
    public Result<VerifyResponse> verify(@RequestBody VerifyRequest request) {
        VerifyResult result = userService.verify(request.tenantId() == null ? 0L : request.tenantId(),
                request.tenantCode(), request.tenantDomain(), request.username(), request.password());
        if (result == null) {
            return Result.fail(com.maas.common.core.error.ErrorCode.INVALID_PARAM, "用户名或密码错误");
        }
        return Result.ok(new VerifyResponse(result.userId(), result.username(), result.role(),
                result.tenantId(), result.mustChangePassword()));
    }
}
