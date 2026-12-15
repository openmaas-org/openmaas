package com.maas.artifact.adapter.web;

import com.maas.artifact.adapter.web.dto.PublicCardDiffResponse;
import com.maas.artifact.adapter.web.dto.PublicCardVersionResponse;
import com.maas.artifact.adapter.web.dto.PublicExportRequest;
import com.maas.artifact.adapter.web.dto.PublicExportResponse;
import com.maas.artifact.adapter.web.dto.PublicFastPublishRequest;
import com.maas.artifact.adapter.web.dto.PublicFastPublishResponse;
import com.maas.artifact.adapter.web.dto.PublicModelCardRequest;
import com.maas.artifact.adapter.web.dto.PublicModelCardResponse;
import com.maas.artifact.adapter.web.dto.PublicPreflightCheckResponse;
import com.maas.artifact.adapter.web.dto.PublicPreflightResponse;
import com.maas.artifact.adapter.web.dto.PublicReviewRequest;
import com.maas.artifact.adapter.web.dto.PublicRollbackRequest;
import com.maas.artifact.adapter.web.dto.PublicationPlatformResponse;
import com.maas.artifact.app.dto.PublicCardVersionView;
import com.maas.artifact.app.dto.FastPublishResult;
import com.maas.artifact.app.dto.PublicExportResult;
import com.maas.artifact.app.dto.PublicModelCardView;
import com.maas.artifact.app.dto.PublicationLaneView;
import com.maas.artifact.app.dto.PublicPreflightResult;
import com.maas.artifact.app.service.PublicModelCardService;
import com.maas.artifact.app.service.PublicationLaneService;
import com.maas.common.core.result.Result;
import com.maas.common.web.security.RequireRole;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 公开 Model Card：草稿、预检与导出。 */
@Tag(name = "公开 Model Card", description = "公开卡、公开预检与 HF/MS 导出")
@RestController
@RequestMapping("/api/v1/artifacts")
public class PublicModelCardController {

    private final PublicModelCardService service;
    private final PublicationLaneService laneService;

    public PublicModelCardController(PublicModelCardService service,
                                     PublicationLaneService laneService) {
        this.service = service;
        this.laneService = laneService;
    }

    /** 查询公开卡。 */
    @Operation(summary = "查询公开 Model Card")
    @GetMapping("/{id}/public-model-card")
    public Result<PublicModelCardResponse> get(@PathVariable Long id) {
        return Result.ok(toResponse(service.get(id)));
    }

    /** 保存公开卡草稿。 */
    @Operation(summary = "保存公开 Model Card")
    @PutMapping("/{id}/public-model-card")
    public Result<PublicModelCardResponse> save(
            @PathVariable Long id, @Valid @RequestBody PublicModelCardRequest request) {
        return Result.ok(toResponse(service.save(id, request.publicModelCardJson())));
    }

    /** 从内部卡生成公开草稿。 */
    @Operation(summary = "生成公开 Model Card 草稿")
    @PostMapping("/{id}/public-model-card/draft")
    public Result<PublicModelCardResponse> draft(@PathVariable Long id) {
        return Result.ok(toResponse(service.draft(id)));
    }

    /** 公开预检。 */
    @Operation(summary = "公开预检")
    @GetMapping("/{id}/public-model-card/preflight")
    public Result<PublicPreflightResponse> preflight(@PathVariable Long id) {
        return Result.ok(toResponse(service.preflight(id)));
    }

    /** 公开发布通道判定。 */
    @Operation(summary = "公开发布通道判定")
    @GetMapping("/{id}/publication/lane")
    public Result<PublicationLaneView> lane(@PathVariable Long id) {
        return Result.ok(laneService.detect(id));
    }

    /** 提交审批。 */
    @Operation(summary = "提交公开卡审批")
    @PostMapping("/{id}/public-model-card/submit")
    public Result<PublicModelCardResponse> submit(
            @PathVariable Long id,
            @RequestBody(required = false) PublicReviewRequest request) {
        boolean ack = request != null && request.acknowledgeWarnings();
        return Result.ok(toResponse(service.submit(id, ack)));
    }

    /** 审批通过；平台管理员或租户管理员。 */
    @Operation(summary = "审批通过公开卡")
    @RequireRole({"TENANT_ADMIN"})
    @PostMapping("/{id}/public-model-card/approve")
    public Result<PublicModelCardResponse> approve(
            @PathVariable Long id,
            @RequestBody(required = false) PublicReviewRequest request) {
        return Result.ok(toResponse(service.approve(id, request == null ? null : request.note())));
    }

    /** 审批驳回；平台管理员或租户管理员。 */
    @Operation(summary = "驳回公开卡")
    @RequireRole({"TENANT_ADMIN"})
    @PostMapping("/{id}/public-model-card/reject")
    public Result<PublicModelCardResponse> reject(
            @PathVariable Long id,
            @RequestBody(required = false) PublicReviewRequest request) {
        return Result.ok(toResponse(service.reject(id, request == null ? null : request.note())));
    }

    /** 标记已发布。 */
    @Operation(summary = "标记公开卡已发布")
    @PostMapping("/{id}/public-model-card/publish")
    public Result<PublicModelCardResponse> publish(@PathVariable Long id) {
        return Result.ok(toResponse(service.publish(id)));
    }

    /** 公开卡版本历史。 */
    @Operation(summary = "公开卡版本历史")
    @GetMapping("/{id}/public-model-card/versions")
    public Result<List<PublicCardVersionResponse>> versions(@PathVariable Long id) {
        List<PublicCardVersionResponse> rows = service.versions(id).stream()
                .map(this::toResponse)
                .toList();
        return Result.ok(rows);
    }

    /** 公开卡版本 diff。 */
    @Operation(summary = "公开卡版本 diff")
    @GetMapping("/{id}/public-model-card/diff")
    public Result<List<PublicCardDiffResponse>> diff(
            @PathVariable Long id,
            @RequestParam(required = false) Integer fromVersion,
            @RequestParam(required = false) Integer toVersion) {
        List<PublicCardDiffResponse> rows = service.diff(id, fromVersion, toVersion).stream()
                .map(item -> new PublicCardDiffResponse(item.field(), item.before(), item.after()))
                .toList();
        return Result.ok(rows);
    }

    /** 回滚到指定公开卡版本。 */
    @Operation(summary = "回滚公开卡版本")
    @PostMapping("/{id}/public-model-card/rollback")
    public Result<PublicModelCardResponse> rollback(
            @PathVariable Long id, @Valid @RequestBody PublicRollbackRequest request) {
        return Result.ok(toResponse(service.rollback(id, request.version())));
    }

    /** 可用公开导出平台模板。 */
    @Operation(summary = "公开导出平台模板")
    @GetMapping("/publication-platforms")
    public Result<List<PublicationPlatformResponse>> platforms() {
        List<PublicationPlatformResponse> rows = service.platforms().stream()
                .map(p -> new PublicationPlatformResponse(p.code(), p.label(), p.modelIndex()))
                .toList();
        return Result.ok(rows);
    }

    /** 快速通道：自动审批并导出公开包。 */
    @Operation(summary = "快速公开发布")
    @PostMapping("/{id}/public-model-card/fast-publish")
    public Result<PublicFastPublishResponse> fastPublish(
            @PathVariable Long id, @Valid @RequestBody PublicFastPublishRequest request) {
        FastPublishResult result = service.fastPublish(id, request.publicModelCardJson(),
                request.target(), request.attestation());
        PublicExportResponse export = result.export() == null ? null : new PublicExportResponse(
                result.export().target(), result.export().readme(), result.export().metadataJson(),
                result.export().publicationId(), toResponse(result.export().preflight()));
        return Result.ok(new PublicFastPublishResponse(result.status(), result.needsApproval(),
                result.message(), export));
    }

    /** 导出公开包并记录审计快照。 */
    @Operation(summary = "导出公开包")
    @PostMapping("/{id}/public-model-card/export")
    public Result<PublicExportResponse> export(
            @PathVariable Long id, @Valid @RequestBody PublicExportRequest request) {
        PublicExportResult result = service.export(id, request.target(), request.acknowledgeWarnings());
        return Result.ok(new PublicExportResponse(result.target(), result.readme(),
                result.metadataJson(), result.publicationId(), toResponse(result.preflight())));
    }

    private PublicModelCardResponse toResponse(PublicModelCardView view) {
        return new PublicModelCardResponse(view.publicCardJson(),
                view.publicationStatus(), view.publicationTarget(), view.submittedBy(),
                view.submittedAt(), view.reviewedBy(), view.reviewedAt(), view.reviewNote(),
                view.version(), view.publishedAt());
    }

    private PublicCardVersionResponse toResponse(PublicCardVersionView view) {
        return new PublicCardVersionResponse(view.versionNo(), view.status(), view.actor(),
                view.createdAt(), view.publicCardJson());
    }

    private PublicPreflightResponse toResponse(PublicPreflightResult result) {
        List<PublicPreflightCheckResponse> checks = result.checks().stream()
                .map(check -> new PublicPreflightCheckResponse(check.code(), check.status(), check.message()))
                .toList();
        return new PublicPreflightResponse(result.ready(), result.failCount(),
                result.warnCount(), checks);
    }
}
