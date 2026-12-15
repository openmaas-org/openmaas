/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.adapter.web;

import com.maas.chat.adapter.web.dto.AllowlistRequest;
import com.maas.chat.adapter.web.dto.LlmAuditView;
import com.maas.chat.adapter.web.dto.LlmPolicyView;
import com.maas.chat.adapter.web.dto.LlmTestResult;
import com.maas.chat.adapter.web.dto.ModelProfileRequest;
import com.maas.chat.adapter.web.dto.ModelProfileView;
import com.maas.chat.adapter.web.dto.RoleModelRequest;
import com.maas.chat.adapter.web.dto.RoleModelView;
import com.maas.chat.app.service.ChatModelAdminService;
import com.maas.chat.app.support.CurrentUser;
import com.maas.common.core.result.Result;
import com.maas.common.core.tenant.TenantContext;
import com.maas.common.web.security.RequireRole;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 租户 external LLM 配置与平台 allowlist 管理。 */
@Tag(name = "对话-模型配置")
@RestController
@RequestMapping("/api/v1/chat")
@RequireRole({"PLATFORM_ADMIN", "TENANT_ADMIN"})
public class ChatModelAdminController {

    private final ChatModelAdminService adminService;

    public ChatModelAdminController(ChatModelAdminService adminService) {
        this.adminService = adminService;
    }

    /** 策略。 */
    @Operation(summary = "读取 external LLM 策略")
    @GetMapping("/model-profiles/policy")
    public Result<LlmPolicyView> policy() {
        return Result.ok(adminService.policy(TenantContext.getTenantId()));
    }

    /** 数据出境确认/关闭。 */
    @Operation(summary = "确认 external LLM 数据出境")
    @PostMapping("/model-profiles/policy/ack")
    public Result<LlmPolicyView> ack(@RequestParam(defaultValue = "true") boolean enabled) {
        long tenantId = TenantContext.getTenantId();
        return Result.ok(adminService.ack(tenantId, CurrentUser.requireUserId(), enabled));
    }

    /** 配置列表。 */
    @Operation(summary = "external LLM 配置列表")
    @GetMapping("/model-profiles")
    public Result<List<ModelProfileView>> profiles() {
        return Result.ok(adminService.profiles(TenantContext.getTenantId()));
    }

    /** 创建配置。 */
    @Operation(summary = "创建 external LLM 配置")
    @PostMapping("/model-profiles")
    public Result<ModelProfileView> create(@Valid @RequestBody ModelProfileRequest request) {
        long tenantId = TenantContext.getTenantId();
        return Result.ok(adminService.create(tenantId, CurrentUser.requireUserId(), request));
    }

    /** 更新配置。 */
    @Operation(summary = "更新 external LLM 配置")
    @PutMapping("/model-profiles/{id}")
    public Result<ModelProfileView> update(@PathVariable long id,
                                           @Valid @RequestBody ModelProfileRequest request) {
        long tenantId = TenantContext.getTenantId();
        return Result.ok(adminService.update(tenantId, CurrentUser.requireUserId(), id, request));
    }

    /** 删除配置。 */
    @Operation(summary = "删除 external LLM 配置")
    @DeleteMapping("/model-profiles/{id}")
    public Result<Void> delete(@PathVariable long id) {
        adminService.delete(TenantContext.getTenantId(), CurrentUser.requireUserId(), id);
        return Result.ok();
    }

    /** 设为默认。 */
    @Operation(summary = "设置默认 external LLM 配置")
    @PostMapping("/model-profiles/{id}/default")
    public Result<Void> setDefault(@PathVariable long id) {
        adminService.setDefault(TenantContext.getTenantId(), CurrentUser.requireUserId(), id);
        return Result.ok();
    }

    /** 连通性测试。 */
    @Operation(summary = "测试 external LLM 连通性")
    @PostMapping("/model-profiles/{id}/test")
    public Result<LlmTestResult> test(@PathVariable long id) {
        return Result.ok(adminService.test(TenantContext.getTenantId(),
                CurrentUser.requireUserId(), id));
    }

    /** 角色模型列表。 */
    @Operation(summary = "角色模型配置列表")
    @GetMapping("/model-profiles/roles")
    public Result<List<RoleModelView>> roles() {
        return Result.ok(adminService.roles(TenantContext.getTenantId()));
    }

    /** 更新角色人设。 */
    @Operation(summary = "更新角色人设")
    @PutMapping("/agent-profiles/{participantId}/persona")
    public Result<Void> persona(@PathVariable long participantId,
                                @Valid @RequestBody com.maas.chat.adapter.web.dto.RolePersonaRequest request) {
        adminService.updatePersona(TenantContext.getTenantId(), CurrentUser.requireUserId(),
                participantId, request);
        return Result.ok();
    }

    /** 设置角色模型。 */
    @Operation(summary = "设置角色模型")
    @PutMapping("/agent-profiles/{participantId}/model")
    public Result<Void> selectRole(@PathVariable long participantId,
                                   @Valid @RequestBody RoleModelRequest request) {
        adminService.selectRole(TenantContext.getTenantId(), CurrentUser.requireUserId(),
                participantId, request);
        return Result.ok();
    }

    /** 审计。 */
    @Operation(summary = "LLM 配置审计")
    @GetMapping("/model-profiles/audit")
    public Result<List<LlmAuditView>> audit(@RequestParam(defaultValue = "50") int limit) {
        return Result.ok(adminService.audits(TenantContext.getTenantId(), limit));
    }

    /** allowlist 列表（平台管理员）。 */
    @Operation(summary = "external LLM 域名白名单")
    @GetMapping("/external-allowlist")
    @RequireRole({"PLATFORM_ADMIN"})
    public Result<List<String>> allowlist() {
        return Result.ok(adminService.allowlist());
    }

    /** 增加 allowlist（平台管理员）。 */
    @Operation(summary = "增加 external LLM 域名白名单")
    @PostMapping("/external-allowlist")
    @RequireRole({"PLATFORM_ADMIN"})
    public Result<Void> addAllowlist(@Valid @RequestBody AllowlistRequest request) {
        adminService.addAllowlist(CurrentUser.requireUserId(), request);
        return Result.ok();
    }

    /** 删除 allowlist（平台管理员）。 */
    @Operation(summary = "删除 external LLM 域名白名单")
    @DeleteMapping("/external-allowlist")
    @RequireRole({"PLATFORM_ADMIN"})
    public Result<Void> removeAllowlist(@RequestParam String host) {
        adminService.removeAllowlist(CurrentUser.requireUserId(), host);
        return Result.ok();
    }
}
