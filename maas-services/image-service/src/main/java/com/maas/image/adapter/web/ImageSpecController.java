package com.maas.image.adapter.web;

import com.maas.common.core.result.PageResult;
import com.maas.common.core.result.Result;
import com.maas.common.web.security.RequirePermission;
import com.maas.image.adapter.web.dto.ImageSpecResponse;
import com.maas.image.adapter.web.dto.ImageSpecDetailResponse;
import com.maas.image.adapter.web.dto.SpecStatsResponse;
import com.maas.image.adapter.web.dto.BuildTaskResponse;
import com.maas.image.adapter.web.dto.SpecValidationResponse;
import com.maas.image.app.dto.SpecConvertResult;
import com.maas.image.app.dto.SpecFormatResult;
import com.maas.image.app.support.SpecDiff;
import com.maas.image.domain.entity.ImageSpecHistory;
import com.maas.image.app.service.ImageSpecService;
import com.maas.image.domain.entity.ImageSpec;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/** 镜像规约接口。分层：adapter/web。 */
@Tag(name = "镜像规约")
@RestController
@RequestMapping("/api/v1/images/specs")
public class ImageSpecController {

    private final ImageSpecService service;

    public ImageSpecController(ImageSpecService service) {
        this.service = service;
    }

    @Operation(summary = "分页查询规约")
    @RequirePermission(module = "image", action = "read")
    @GetMapping
    public Result<PageResult<ImageSpecResponse>> page(@RequestParam(required = false) String keyword,
                                                      @RequestParam(required = false) String sort,
                                                      @RequestParam(defaultValue = "1") long page,
                                                      @RequestParam(defaultValue = "20") long size) {
        var result = service.pageView(keyword, sort, page, size);
        return Result.ok(PageResult.of(result.page(), result.size(), result.total(),
                result.records().stream().map(this::toResponse).toList()));
    }

    @Operation(summary = "创建规约")
    @RequirePermission(module = "image", action = "create")
    @PostMapping
    public Result<ImageSpecDetailResponse> create(@RequestBody Map<String, Object> body) {
        String specJson = String.valueOf(body.get("specJson"));
        return Result.ok(toDetailResponse(service.detailView(service.create(specJson).getId())));
    }

    @Operation(summary = "校验规约（不保存）")
    @RequirePermission(module = "image", action = "read")
    @PostMapping("/validate")
    public Result<SpecValidationResponse> validate(@RequestBody Map<String, Object> body) {
        var r = service.validate(String.valueOf(body.get("specJson")));
        return Result.ok(new SpecValidationResponse(r.valid(), r.errors(), r.warnings()));
    }

    @Operation(summary = "文本转换（JSON↔YAML）并校验")
    @RequirePermission(module = "image", action = "read")
    @PostMapping("/convert")
    public Result<SpecConvertResult> convert(@RequestBody Map<String, Object> body) {
        return Result.ok(service.convert(String.valueOf(body.get("text")), String.valueOf(body.get("format"))));
    }

    @Operation(summary = "格式化规约文本")
    @RequirePermission(module = "image", action = "read")
    @PostMapping("/format")
    public Result<SpecFormatResult> format(@RequestBody Map<String, Object> body) {
        return Result.ok(service.format(String.valueOf(body.get("text")), String.valueOf(body.get("format"))));
    }

    @Operation(summary = "规约历史版本")
    @RequirePermission(module = "image", action = "read")
    @GetMapping("/{id}/history")
    public Result<java.util.List<ImageSpecHistory>> history(@PathVariable Long id) {
        return Result.ok(service.history(id));
    }

    @Operation(summary = "回滚到历史版本")
    @RequirePermission(module = "image", action = "update")
    @PostMapping("/{id}/rollback/{historyId}")
    public Result<ImageSpecDetailResponse> rollback(@PathVariable Long id, @PathVariable Long historyId) {
        return Result.ok(toDetailResponse(service.detailView(service.rollback(id, historyId).getId())));
    }

    @Operation(summary = "规约差异对比")
    @RequirePermission(module = "image", action = "read")
    @PostMapping("/diff")
    public Result<java.util.List<SpecDiff.Entry>> diff(@RequestBody Map<String, Object> body) {
        return Result.ok(service.diff(String.valueOf(body.get("left")), String.valueOf(body.get("right"))));
    }

    @Operation(summary = "导出规约（JSON 数组 / YAML）")
    @RequirePermission(module = "image", action = "read")
    @GetMapping("/export")
    public Result<String> export(@RequestParam(defaultValue = "yaml") String format) {
        return Result.ok(service.export(format));
    }

    @Operation(summary = "批量导入规约")
    @RequirePermission(module = "image", action = "create")
    @PostMapping("/import")
    public Result<ImageSpecService.ImportResult> importSpecs(@RequestBody Map<String, Object> body) {
        boolean dryRun = Boolean.parseBoolean(String.valueOf(body.getOrDefault("dryRun", "false")));
        return Result.ok(service.importSpecs(String.valueOf(body.get("text")), dryRun));
    }

    @Operation(summary = "批量迁移规约")
    @RequirePermission(module = "image", action = "update")
    @PostMapping("/migrate")
    public Result<ImageSpecService.MigrateResult> migrate(@RequestBody(required = false) Map<String, Object> body) {
        boolean dryRun = body != null && Boolean.parseBoolean(String.valueOf(body.getOrDefault("dryRun", "false")));
        return Result.ok(service.migrate(dryRun));
    }

    @Operation(summary = "规约详情")
    @RequirePermission(module = "image", action = "read")
    @GetMapping("/{id}")
    public Result<ImageSpecDetailResponse> get(@PathVariable Long id) {
        return Result.ok(toDetailResponse(service.detailView(id)));
    }

    @Operation(summary = "更新规约")
    @RequirePermission(module = "image", action = "update")
    @PutMapping("/{id}")
    public Result<ImageSpecDetailResponse> update(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        return Result.ok(toDetailResponse(service.detailView(service.update(id, String.valueOf(body.get("specJson"))).getId())));
    }

    @Operation(summary = "删除规约")
    @RequirePermission(module = "image", action = "delete")
    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return Result.ok();
    }

    @Operation(summary = "规约关联统计（批量，异步填充列表）")
    @RequirePermission(module = "image", action = "read")
    @GetMapping("/stats")
    public Result<java.util.List<SpecStatsResponse>> stats(@RequestParam java.util.List<Long> ids) {
        return Result.ok(service.stats(ids).stream()
                .map(s -> new SpecStatsResponse(s.id(), s.historyCount(), s.buildCount(),
                        s.latestBuildStatus(), s.latestBuildAt(), s.latestBuildId()))
                .toList());
    }

    @Operation(summary = "单个规约关联统计")
    @RequirePermission(module = "image", action = "read")
    @GetMapping("/{id}/stats")
    public Result<SpecStatsResponse> statsOne(@PathVariable Long id) {
        var s = service.stats(java.util.List.of(id)).get(0);
        return Result.ok(new SpecStatsResponse(s.id(), s.historyCount(), s.buildCount(),
                s.latestBuildStatus(), s.latestBuildAt(), s.latestBuildId()));
    }

    @Operation(summary = "规约关联构建（分页）")
    @RequirePermission(module = "image", action = "read")
    @GetMapping("/{id}/builds")
    public Result<PageResult<BuildTaskResponse>> builds(@PathVariable Long id,
                                                        @RequestParam(defaultValue = "1") long page,
                                                        @RequestParam(defaultValue = "20") long size) {
        var result = service.builds(id, page, size);
        return Result.ok(PageResult.of(result.page(), result.size(), result.total(),
                result.records().stream().map(BuildTaskAssembler::toResponse).toList()));
    }

    private ImageSpecResponse toResponse(com.maas.image.app.dto.SpecListItem s) {
        return new ImageSpecResponse(s.id(), s.name(), s.description(), s.baseImage(), s.platforms(),
                s.vendor(), s.accelerator(), s.labelsJson(), s.specHash(), s.createdAt(), s.updatedAt());
    }

    private ImageSpecDetailResponse toDetailResponse(com.maas.image.app.dto.SpecDetailView s) {
        return new ImageSpecDetailResponse(s.id(), s.name(), s.description(), s.labelsJson(), s.specJson(),
                s.baseImage(), s.platforms(), s.vendor(), s.accelerator(), s.specHash(),
                s.createdBy(), s.updatedBy(), s.createdAt(), s.updatedAt());
    }
}
