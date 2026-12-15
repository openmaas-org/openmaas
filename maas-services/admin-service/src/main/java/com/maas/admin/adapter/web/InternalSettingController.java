/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.adapter.web;

import com.maas.admin.app.service.SystemSettingService;
import com.maas.common.core.result.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.web.bind.annotation.RestController;

/**
 * 系统设置内部接口（运行时读取明文值）。
 *
 * <p>分层：adapter/web。仅集群内访问。</p>
 */
@Tag(name = "内部-系统设置")
@RestController
@RequestMapping("/internal/admin/settings")
public class InternalSettingController {

    private final SystemSettingService settingService;

    public InternalSettingController(SystemSettingService settingService) {
        this.settingService = settingService;
    }

    /** 读取明文设置值。 */
    @Operation(summary = "读取系统设置值")
    @GetMapping
    public Result<String> get(@RequestParam long tenantId, @RequestParam String key) {
        return Result.ok(settingService.resolve(tenantId, key));
    }

    /** 读取全部设置明文（供运行时启动加载）。 */
    @Operation(summary = "读取全部系统设置")
    @GetMapping("/all")
    public Result<Map<String, String>> all(@RequestParam long tenantId) {
        Map<String, String> values = new LinkedHashMap<>();
        for (SystemSettingService.Item item : settingService.list(tenantId)) {
            values.put(item.key(), settingService.resolve(tenantId, item.key()));
        }
        return Result.ok(values);
    }
}
