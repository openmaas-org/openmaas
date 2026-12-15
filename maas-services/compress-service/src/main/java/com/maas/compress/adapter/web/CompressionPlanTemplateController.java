package com.maas.compress.adapter.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.result.Result;
import com.maas.common.web.security.RequireRole;
import com.maas.common.web.security.UserContext;
import com.maas.compress.adapter.web.dto.CompressionPlanDetailResponse;
import com.maas.compress.adapter.web.dto.CompressionPlanTemplateCreateRequest;
import com.maas.compress.adapter.web.dto.CompressionPlanTemplateInstantiateRequest;
import com.maas.compress.adapter.web.dto.CompressionPlanTemplateResponse;
import com.maas.compress.adapter.web.dto.CompressionPlanTemplateReviewRequest;
import com.maas.compress.adapter.web.dto.CompressionPlanTemplateVersionResponse;
import com.maas.compress.app.service.CompressionPlanTemplateService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** 压缩方案模板接口。 */
@RestController
@RequestMapping("/api/v1/compression-plan-templates")
public class CompressionPlanTemplateController {

    private final CompressionPlanTemplateService service;
    private final ObjectMapper objectMapper;

    public CompressionPlanTemplateController(CompressionPlanTemplateService service,
                                             ObjectMapper objectMapper) {
        this.service = service;
        this.objectMapper = objectMapper;
    }

    /** 查询全部可见模板。 */
    @GetMapping
    public Result<List<CompressionPlanTemplateResponse>> list() {
        return Result.ok(service.list());
    }

    /** 查询模板详情。 */
    @GetMapping("/{id}")
    public Result<CompressionPlanTemplateResponse> detail(@PathVariable Long id) {
        return Result.ok(service.detail(id));
    }

    /** 创建草稿模板。 */
    @RequireRole({UserContext.ROLE_PLATFORM_ADMIN, "TENANT_ADMIN"})
    @PostMapping
    public Result<CompressionPlanTemplateResponse> create(
            @Valid @RequestBody CompressionPlanTemplateCreateRequest request) {
        return Result.ok(service.create(request));
    }

    /** 更新草稿模板。 */
    @RequireRole({UserContext.ROLE_PLATFORM_ADMIN, "TENANT_ADMIN"})
    @PutMapping("/{id}")
    public Result<CompressionPlanTemplateResponse> update(
            @PathVariable Long id,
            @Valid @RequestBody CompressionPlanTemplateCreateRequest request) {
        return Result.ok(service.update(id, request));
    }

    /** 提交审核。 */
    @RequireRole({UserContext.ROLE_PLATFORM_ADMIN, "TENANT_ADMIN"})
    @PostMapping("/{id}/submit-review")
    public Result<CompressionPlanTemplateResponse> submitReview(@PathVariable Long id) {
        return Result.ok(service.submitReview(id));
    }

    /** 审核通过（平台管理员）。 */
    @RequireRole({UserContext.ROLE_PLATFORM_ADMIN})
    @PostMapping("/{id}/approve")
    public Result<CompressionPlanTemplateResponse> approve(
            @PathVariable Long id,
            @RequestBody(required = false) CompressionPlanTemplateReviewRequest request) {
        return Result.ok(service.approve(id, request));
    }

    /** 审核驳回（平台管理员）。 */
    @RequireRole({UserContext.ROLE_PLATFORM_ADMIN})
    @PostMapping("/{id}/reject")
    public Result<CompressionPlanTemplateResponse> reject(
            @PathVariable Long id,
            @RequestBody(required = false) CompressionPlanTemplateReviewRequest request) {
        return Result.ok(service.reject(id, request));
    }

    /** 发布模板。 */
    @RequireRole({UserContext.ROLE_PLATFORM_ADMIN, "TENANT_ADMIN"})
    @PostMapping("/{id}/publish")
    public Result<CompressionPlanTemplateResponse> publish(@PathVariable Long id) {
        return Result.ok(service.publish(id));
    }

    /** 归档模板。 */
    @RequireRole({UserContext.ROLE_PLATFORM_ADMIN, "TENANT_ADMIN"})
    @PostMapping("/{id}/archive")
    public Result<CompressionPlanTemplateResponse> archive(@PathVariable Long id) {
        return Result.ok(service.archive(id));
    }

    /** 模板历史版本。 */
    @GetMapping("/{id}/versions")
    public Result<List<CompressionPlanTemplateVersionResponse>> versions(@PathVariable Long id) {
        return Result.ok(service.versions(id));
    }

    /** 回滚历史版本为新的草稿。 */
    @RequireRole({UserContext.ROLE_PLATFORM_ADMIN, "TENANT_ADMIN"})
    @PostMapping("/{id}/rollback/{version}")
    public Result<CompressionPlanTemplateResponse> rollback(@PathVariable Long id,
                                                            @PathVariable int version) {
        return Result.ok(service.rollback(id, version));
    }

    /** 从模板实例化 draft 方案。 */
    @PostMapping("/{id}/instantiate")
    public Result<CompressionPlanDetailResponse> instantiate(
            @PathVariable Long id,
            @Valid @RequestBody CompressionPlanTemplateInstantiateRequest request) {
        return Result.ok(CompressionPlanWebAssembler.toResponse(
                service.instantiate(id, request), objectMapper));
    }
}
