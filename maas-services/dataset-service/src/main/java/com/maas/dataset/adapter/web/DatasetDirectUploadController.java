/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.adapter.web;

import com.maas.common.core.result.Result;
import com.maas.common.core.tenant.TenantContext;
import com.maas.common.web.MinioPublicEndpointResolver;
import com.maas.common.web.security.RequirePermission;
import com.maas.dataset.adapter.web.dto.DatasetResponse;
import com.maas.dataset.app.service.DatasetDirectUploadService;
import com.maas.dataset.domain.entity.Dataset;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import jakarta.servlet.http.HttpServletRequest;

import java.util.List;
import java.util.Map;

/**
 * 数据集浏览器直传接口：签发预签名 URL / 分片、注册已上传文件。
 *
 * <p>分层：adapter/web。文件流不经过服务端，直传 MinIO；键受数据集前缀约束。</p>
 */
@Tag(name = "数据集直传", description = "浏览器预签名直传（小文件 PUT / 大文件分片断点）")
@RestController
@RequestMapping("/api/v1/datasets")
@RequirePermission(module = "dataset", action = "read")
public class DatasetDirectUploadController {

    private static final Logger log = LoggerFactory.getLogger(DatasetDirectUploadController.class);

    private final DatasetDirectUploadService service;
    private final MinioPublicEndpointResolver publicEndpointResolver;

    public DatasetDirectUploadController(DatasetDirectUploadService service,
                                         MinioPublicEndpointResolver publicEndpointResolver) {
        this.service = service;
        this.publicEndpointResolver = publicEndpointResolver;
    }

    /** 初始化直传。 */
    @Operation(summary = "初始化直传", description = "小文件返回预签名 PUT；大文件返回分片 uploadId")
    @RequirePermission(module = "dataset", action = "upload")
    @PostMapping("/{id}/direct-uploads/init")
    public Result<DatasetDirectUploadService.InitResult> init(
            @PathVariable Long id, @RequestBody InitRequest request,
            HttpServletRequest httpRequest) {
        return Result.ok(service.init(id, request.path(), request.size(),
                publicEndpointResolver.resolve(httpRequest)));
    }

    /** 分片预签名 URL。 */
    @Operation(summary = "分片预签名", description = "返回指定分片的预签名 PUT URL")
    @RequirePermission(module = "dataset", action = "upload")
    @GetMapping("/{id}/direct-uploads/presign")
    public Result<String> presign(@PathVariable Long id, @RequestParam String key,
                                  @RequestParam String uploadId, @RequestParam int partNumber,
                                  HttpServletRequest request) {
        return Result.ok(service.presignPart(id, key, uploadId, partNumber,
                publicEndpointResolver.resolve(request)));
    }

    /** 完成分片上传。 */
    @Operation(summary = "完成分片", description = "合并分片为对象")
    @RequirePermission(module = "dataset", action = "upload")
    @PostMapping("/{id}/direct-uploads/complete")
    public Result<Void> complete(@PathVariable Long id, @RequestBody CompleteRequest request) {
        java.util.Map<Integer, String> parts = new java.util.TreeMap<>();
        if (request.parts() != null) {
            for (PartItem item : request.parts()) {
                parts.put(item.partNumber(), item.etag());
            }
        }
        service.complete(id, request.key(), request.uploadId(), parts);
        return Result.ok(null);
    }

    /** 中止分片上传。 */
    @Operation(summary = "中止分片", description = "清理未完成分片")
    @RequirePermission(module = "dataset", action = "upload")
    @PostMapping("/{id}/direct-uploads/abort")
    public Result<Void> abort(@PathVariable Long id, @RequestBody AbortRequest request) {
        service.abort(id, request.key(), request.uploadId());
        return Result.ok(null);
    }

    /** 收尾：写清单并置数据集可用。 */
    @Operation(summary = "直传收尾", description = "写 _manifest.json、回写大小/校验和并置 available")
    @RequirePermission(module = "dataset", action = "upload")
    @PostMapping("/{id}/direct-uploads/finalize")
    public Result<DatasetResponse> finalizeUpload(@PathVariable Long id,
                                                  @RequestBody FinalizeRequest request) {
        Dataset dataset = service.finalizeUpload(id, request.entries());
        log.debug("[REST EXIT] POST /api/v1/datasets/{}/direct-uploads/finalize files={}",
                id, request.entries() == null ? 0 : request.entries().size());
        return Result.ok(DatasetWebAssembler.toResponse(dataset, TenantContext.getTenantId()));
    }

    /** 初始化请求。 */
    public record InitRequest(String path, long size) {
    }

    /** 分片项。 */
    public record PartItem(int partNumber, String etag) {
    }

    /** 完成请求。 */
    public record CompleteRequest(String key, String uploadId, List<PartItem> parts) {
    }

    /** 中止请求。 */
    public record AbortRequest(String key, String uploadId) {
    }

    /** 收尾请求。 */
    public record FinalizeRequest(List<Map<String, Object>> entries) {
    }
}
