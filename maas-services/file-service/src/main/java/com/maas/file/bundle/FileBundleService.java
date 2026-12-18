package com.maas.file.bundle;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.minio.MinioTemplate;
import com.maas.file.storage.StorageResolver;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.io.BufferedOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** 大文件异步打包。 */
@Service
public class FileBundleService {

    private static final Logger log = LoggerFactory.getLogger(FileBundleService.class);
    private static final String EXPORT_BUCKET = "maas-artifacts";
    private static final long EXPIRE_SECONDS = 900;

    private final FileExportJobRepository repository;
    private final StorageResolver resolver;
    private final MinioTemplate minio;
    private final FileBundleNotifier notifier;

    public FileBundleService(FileExportJobRepository repository, StorageResolver resolver,
                             MinioTemplate minio, FileBundleNotifier notifier) {
        this.repository = repository;
        this.resolver = resolver;
        this.minio = minio;
        this.notifier = notifier;
    }

    /** 提交打包任务。 */
    public FileExportJob submit(Long tenantId, String userId, String domain, Long sourceId) {
        resolver.resolveUri(domain, sourceId);
        return repository.save(new FileExportJob(null, tenantId, userId, domain, sourceId,
                "queued", null, null, null, null, null, null, null, null,
                OffsetDateTime.now().plusHours(24)));
    }

    /** 查询任务。 */
    public FileExportJob get(Long tenantId, String userId, Long id) {
        return repository.find(tenantId, userId, id)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "打包任务不存在"));
    }

    /** 下载地址（按当前请求解析浏览器可达 MinIO endpoint）。 */
    public String downloadUrl(FileExportJob job, String publicEndpoint) {
        if (!"succeeded".equals(job.status()) || job.bucket() == null || job.objectKey() == null) {
            return null;
        }
        return minio.presignGetPublic(job.bucket(), job.objectKey(), EXPIRE_SECONDS, publicEndpoint);
    }

    /** 异步打包。 */
    @Async("fileBundleExecutor")
    public void run(Long jobId) {
        FileExportJob job = repository.findById(jobId).orElse(null);
        if (job == null) return;
        repository.update(new FileExportJob(job.id(), job.tenantId(), job.userId(), job.domain(),
                job.sourceId(), "running", null, null, null, null, null, job.createdAt(),
                OffsetDateTime.now(), null, job.expiresAt()));
        Path temp = null;
        try {
            String uri = resolver.resolveUri(job.domain(), job.sourceId());
            String prefix = uri.startsWith("s3://") ? uri.substring(5) : uri;
            int slash = prefix.indexOf('/');
            String bucket = prefix.substring(0, slash);
            String base = prefix.substring(slash + 1);
            List<MinioTemplate.ObjectEntry> entries = minio.listObjects(bucket, base);
            temp = Files.createTempFile("maas-bundle-", ".zip");
            int count = 0;
            try (OutputStream fileOut = Files.newOutputStream(temp);
                 ZipOutputStream zip = new ZipOutputStream(new BufferedOutputStream(fileOut))) {
                for (MinioTemplate.ObjectEntry entry : entries) {
                    if (entry.size() == 0) continue;
                    String name = entry.objectKey().startsWith(base)
                            ? entry.objectKey().substring(base.length()) : entry.objectKey();
                    zip.putNextEntry(new ZipEntry(name));
                    try (InputStream in = minio.getObject(bucket, entry.objectKey())) {
                        in.transferTo(zip);
                    }
                    zip.closeEntry();
                    count++;
                }
            }
            String objectKey = "exports/tenant-" + job.tenantId() + "/bundle-" + job.id() + ".zip";
            long size = Files.size(temp);
            try (InputStream in = Files.newInputStream(temp)) {
                minio.putObject(EXPORT_BUCKET, objectKey, in, size, "application/zip");
            }
            FileExportJob success = new FileExportJob(job.id(), job.tenantId(), job.userId(),
                    job.domain(), job.sourceId(), "succeeded", null, EXPORT_BUCKET, objectKey,
                    size, count, job.createdAt(), job.startedAt(), OffsetDateTime.now(),
                    job.expiresAt());
            repository.update(success);
            notifier.completed(job.tenantId(), job.userId(), job.domain(), job.sourceId(), true, null);
            log.info("[FILE BUNDLE] succeeded id={} files={} size={}", job.id(), count, size);
        } catch (Exception ex) {
            repository.update(new FileExportJob(job.id(), job.tenantId(), job.userId(), job.domain(),
                    job.sourceId(), "failed", ex.getMessage(), null, null, null, null,
                    job.createdAt(), job.startedAt(), OffsetDateTime.now(), job.expiresAt()));
            notifier.completed(job.tenantId(), job.userId(), job.domain(), job.sourceId(), false,
                    ex.getMessage());
            log.warn("[FILE BUNDLE] failed id={}: {}", job.id(), ex.getMessage());
        } finally {
            if (temp != null) {
                try { Files.deleteIfExists(temp); } catch (Exception ignored) { }
            }
        }
    }

    /** 清理过期包和任务。 */
    @Scheduled(fixedDelayString = "${maas.file.bundle-cleanup-ms:3600000}")
    public void cleanup() {
        for (FileExportJob job : repository.expired(50)) {
            if (job.bucket() != null && job.objectKey() != null) {
                try { minio.remove(job.bucket(), job.objectKey()); } catch (Exception ignored) { }
            }
            repository.delete(job.id());
        }
    }

}
