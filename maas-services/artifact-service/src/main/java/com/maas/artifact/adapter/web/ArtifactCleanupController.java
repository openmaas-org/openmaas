package com.maas.artifact.adapter.web;

import com.maas.artifact.adapter.web.dto.ArtifactCleanupRequest;
import com.maas.artifact.adapter.web.dto.ArtifactRetentionRequest;
import com.maas.artifact.app.dto.ArtifactCleanupCheck;
import com.maas.artifact.app.dto.ArtifactCleanupModels.Job;
import com.maas.artifact.app.service.ArtifactCleanupService;
import com.maas.common.core.result.Result;
import com.maas.common.web.security.RequireRole;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 制品清理：请求、取消与任务查询。 */
@Tag(name = "制品清理", description = "引用检查、7 天缓冲与物理删除")
@RestController
@RequestMapping("/api/v1/artifacts")
@RequireRole({"TENANT_ADMIN"})
public class ArtifactCleanupController {

    private final ArtifactCleanupService service;

    public ArtifactCleanupController(ArtifactCleanupService service) {
        this.service = service;
    }

    /** 提交清理请求。 */
    @Operation(summary = "提交制品清理请求")
    @PostMapping("/{id}/cleanup")
    public Result<Job> request(@PathVariable Long id,
                               @RequestBody(required = false) ArtifactCleanupRequest request) {
        return Result.ok(service.request(id, request == null ? null : request.reason()));
    }

    /** 设置 legal hold / 保留期。 */
    @Operation(summary = "设置制品 legal hold / 保留期")
    @PostMapping("/{id}/retention-policy")
    public Result<ArtifactCleanupCheck> retention(@PathVariable Long id,
                                                  @RequestBody ArtifactRetentionRequest request) {
        return Result.ok(service.setRetention(id, request.legalHold(), request.reason(),
                request.retentionUntil()));
    }

    /** 清理前置检查（只读）。 */
    @Operation(summary = "制品清理前置检查")
    @GetMapping("/{id}/cleanup/check")
    public Result<ArtifactCleanupCheck> check(@PathVariable Long id) {
        return Result.ok(service.check(id));
    }

    /** 取消清理请求并恢复制品。 */
    @Operation(summary = "取消制品清理")
    @PostMapping("/cleanup/{jobId}/cancel")
    public Result<Job> cancel(@PathVariable Long jobId) {
        return Result.ok(service.cancel(jobId));
    }

    /** 查询清理任务。 */
    @Operation(summary = "查询制品清理任务")
    @GetMapping("/cleanup/jobs")
    public Result<List<Job>> jobs(@RequestParam(required = false) String status,
                                  @RequestParam(defaultValue = "50") int limit) {
        return Result.ok(service.jobs(status, limit));
    }
}
