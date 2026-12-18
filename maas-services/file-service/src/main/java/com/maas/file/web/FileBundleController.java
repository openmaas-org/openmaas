package com.maas.file.web;

import com.maas.common.core.result.Result;
import com.maas.common.web.MinioPublicEndpointResolver;
import com.maas.file.bundle.FileBundleService;
import com.maas.file.bundle.FileExportJob;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;

import java.time.OffsetDateTime;

/** 大文件异步打包接口（前端直连）。 */
@RestController
@RequestMapping("/api/v1/files/export-bundles")
public class FileBundleController {

    private final FileBundleService service;
    private final MinioPublicEndpointResolver publicEndpointResolver;

    public FileBundleController(FileBundleService service,
                                MinioPublicEndpointResolver publicEndpointResolver) {
        this.service = service;
        this.publicEndpointResolver = publicEndpointResolver;
    }

    /** 提交打包任务。 */
    @PostMapping
    public Result<Response> submit(@RequestBody Request request,
                                   @RequestAttribute(value = "maasTenantId", required = false) String tenant,
                                   @RequestAttribute(value = "maasUser", required = false) String user,
                                   HttpServletRequest httpRequest) {
        long tenantId = tenant == null ? 0L : Long.parseLong(tenant);
        FileExportJob job = service.submit(tenantId, user == null ? "" : user,
                request.domain(), request.id());
        service.run(job.id());
        return Result.ok(toResponse(job, publicEndpointResolver.resolve(httpRequest)));
    }

    /** 查询打包任务。 */
    @GetMapping("/{id}")
    public Result<Response> detail(@PathVariable Long id,
                                   @RequestAttribute(value = "maasTenantId", required = false) String tenant,
                                   @RequestAttribute(value = "maasUser", required = false) String user,
                                   HttpServletRequest request) {
        long tenantId = tenant == null ? 0L : Long.parseLong(tenant);
        return Result.ok(toResponse(service.get(tenantId, user == null ? "" : user, id),
                publicEndpointResolver.resolve(request)));
    }

    private Response toResponse(FileExportJob job, String publicEndpoint) {
        return new Response(job.id(), job.status(), job.message(), job.fileCount(), job.sizeBytes(),
                service.downloadUrl(job, publicEndpoint), 900L, job.expiresAt());
    }

    /** 请求。 */
    public record Request(String domain, Long id) {
    }

    /** 响应。 */
    public record Response(Long id, String status, String message, Integer fileCount,
                           Long sizeBytes, String downloadUrl, Long expiresInSeconds,
                           OffsetDateTime expiresAt) {
    }
}
