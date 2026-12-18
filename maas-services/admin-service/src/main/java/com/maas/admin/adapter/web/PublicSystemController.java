/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.adapter.web;

import com.maas.admin.adapter.web.dto.PublicConfigResponse;
import com.maas.admin.app.service.PublicConfigService;
import com.maas.common.core.result.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 公共系统配置接口（免登录，仅返回公开访问地址）。
 */
@Tag(name = "系统公共配置", description = "当前平台实例的公开访问地址")
@RestController
@RequestMapping("/api/v1/system")
public class PublicSystemController {

    private final PublicConfigService publicConfigService;

    public PublicSystemController(PublicConfigService publicConfigService) {
        this.publicConfigService = publicConfigService;
    }

    /**
     * 当前实例公开访问配置。
     *
     * @param request 当前请求
     * @return 公共访问配置
     */
    @Operation(summary = "公共访问配置", description = "按当前请求 Host 返回网关/API/文件服务/WS/Webhook 地址")
    @GetMapping("/public-config")
    public Result<PublicConfigResponse> publicConfig(HttpServletRequest request) {
        return Result.ok(publicConfigService.resolve(request));
    }
}
