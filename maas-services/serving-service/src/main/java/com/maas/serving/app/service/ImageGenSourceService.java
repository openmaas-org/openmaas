/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.service;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.minio.MinioTemplate;
import com.maas.serving.app.support.ImageSourceFetcher;
import com.maas.serving.domain.entity.ImageGenTaskSource;
import com.maas.serving.domain.repository.ImageGenTaskSourceRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.io.InputStream;
import java.net.URI;
import java.security.MessageDigest;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Collection;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 图像生成来源/来源对照图服务。
 *
 * <p>P0 直连公开 URL；来源对照图保存 MinIO 副本。代理与域名 allowlist 属于 P1。</p>
 */
@Service
public class ImageGenSourceService {

    private static final Logger log = LoggerFactory.getLogger(ImageGenSourceService.class);

    private final ImageGenTaskSourceRepository repository;
    private final ImageSourceFetcher fetcher;
    private final MinioTemplate minio;
    private final String bucket;

    public ImageGenSourceService(ImageGenTaskSourceRepository repository,
                                 ImageSourceFetcher fetcher,
                                 MinioTemplate minio,
                                 @Value("${maas.imagegen.output-bucket:maas-app}") String bucket) {
        this.repository = repository;
        this.fetcher = fetcher;
        this.minio = minio;
        this.bucket = bucket == null || bucket.isBlank() ? "maas-app" : bucket;
    }

    /** 按任务查询来源。 */
    public Optional<ImageGenTaskSource> find(Long taskId) {
        return repository.findById(taskId);
    }

    /** 批量查询来源并按 taskId 索引。 */
    public Map<Long, ImageGenTaskSource> findMap(Collection<Long> taskIds) {
        return repository.findByIds(taskIds).stream()
                .collect(Collectors.toMap(ImageGenTaskSource::getTaskId, Function.identity()));
    }

    /**
     * 为任务创建来源记录；有 URL 时按需启动异步抓取。
     *
     * @param taskId    任务 ID
     * @param tenantId  租户 ID
     * @param sourceUrl 来源 URL，可空
     * @param autoFetch 是否自动抓取公开 URL
     */
    public void attach(Long taskId, Long tenantId, String sourceUrl, boolean autoFetch) {
        if (sourceUrl == null || sourceUrl.isBlank()) {
            return;
        }
        String normalized = normalizeUrl(sourceUrl);
        ImageGenTaskSource source = new ImageGenTaskSource();
        source.setTaskId(taskId);
        source.setTenantId(tenantId);
        source.setSourceUrl(normalized);
        source.setSourceDomain(domain(normalized));
        source.setComparisonStatus(autoFetch ? ImageGenTaskSource.STATUS_PENDING : ImageGenTaskSource.STATUS_NONE);
        source.setCreatedAt(OffsetDateTime.now());
        source.setUpdatedAt(OffsetDateTime.now());
        repository.save(source);
        if (autoFetch) {
            scheduleAfterCommit(taskId);
        }
    }

    /**
     * 上传来源对照图；覆盖已有来源对照图并保留来源 URL。
     *
     * @param taskId  任务 ID
     * @param tenantId 租户 ID
     * @param bytes   图片字节
     */
    public ImageGenTaskSource upload(Long taskId, Long tenantId, byte[] bytes) {
        ImageSourceFetcher.FetchedImage image = fetcher.decodeImage(bytes);
        Optional<ImageGenTaskSource> existing = repository.findById(taskId);
        ImageGenTaskSource source = existing.orElseGet(() -> {
            ImageGenTaskSource created = new ImageGenTaskSource();
            created.setTaskId(taskId);
            created.setTenantId(tenantId);
            created.setComparisonStatus(ImageGenTaskSource.STATUS_NONE);
            created.setCreatedAt(OffsetDateTime.now());
            created.setUpdatedAt(OffsetDateTime.now());
            return created;
        });
        store(source, image);
        if (existing.isPresent()) {
            repository.update(source);
        } else {
            repository.save(source);
        }
        return source;
    }

    /** 删除来源元数据与来源对照图对象。 */
    public void deleteForTask(Long taskId) {
        repository.findById(taskId).ifPresent(source -> {
            removeObject(source.getComparisonBucket(), source.getComparisonKey());
            repository.deleteById(taskId);
        });
    }

    /** 重试任务复制来源元数据与来源对照图副本。 */
    public void copy(Long fromTaskId, Long toTaskId, Long tenantId) {
        repository.findById(fromTaskId).ifPresent(source -> {
            ImageGenTaskSource copy = new ImageGenTaskSource();
            copy.setTaskId(toTaskId);
            copy.setTenantId(tenantId);
            copy.setSourceUrl(source.getSourceUrl());
            copy.setSourceDomain(source.getSourceDomain());
            copy.setSourceTitle(source.getSourceTitle());
            copy.setComparisonStatus(source.hasComparisonImage()
                    ? ImageGenTaskSource.STATUS_PENDING : ImageGenTaskSource.STATUS_NONE);
            copy.setCreatedAt(OffsetDateTime.now());
            copy.setUpdatedAt(OffsetDateTime.now());
            repository.save(copy);
            if (source.hasComparisonImage()) {
                try (InputStream in = minio.getObject(source.getComparisonBucket(), source.getComparisonKey())) {
                    byte[] bytes = in.readNBytes(ImageSourceFetcher.MAX_IMAGE_BYTES + 1);
                    if (bytes.length > ImageSourceFetcher.MAX_IMAGE_BYTES) {
                        copy.markFailed("来源对照图副本超过大小限制");
                        repository.update(copy);
                        return;
                    }
                    store(copy, fetcher.decodeImage(bytes));
                    repository.update(copy);
                } catch (Exception ex) {
                    onImportFailed(copy, "来源对照图复制失败");
                    repository.update(copy);
                }
            } else if (source.getSourceUrl() != null) {
                scheduleAfterCommit(toTaskId);
            }
        });
    }

    /** 读取来源对照图流（调用方关闭）。 */
    public InputStream openComparison(ImageGenTaskSource source) {
        return minio.getObject(source.getComparisonBucket(), source.getComparisonKey());
    }

    /** 事务提交后启动异步抓取，避免后台线程看不到未提交的来源行。 */
    private void scheduleAfterCommit(Long taskId) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    CompletableFuture.runAsync(() -> importFromUrl(taskId));
                }
            });
        } else {
            CompletableFuture.runAsync(() -> importFromUrl(taskId));
        }
    }

    /** 抓取并保存来源对照图；失败只标记来源状态，不影响生成任务。 */
    private void importFromUrl(Long taskId) {
        ImageGenTaskSource source = repository.findById(taskId).orElse(null);
        if (source == null || source.getSourceUrl() == null
                || ImageGenTaskSource.STATUS_READY.equals(source.getComparisonStatus())) {
            return;
        }
        try {
            ImageSourceFetcher.FetchedImage image = fetcher.fetch(source.getSourceUrl());
            // 上传可能在抓取期间完成；上传优先，避免异步抓取覆盖用户上传。
            ImageGenTaskSource latest = repository.findById(taskId).orElse(source);
            if (ImageGenTaskSource.STATUS_READY.equals(latest.getComparisonStatus())) {
                return;
            }
            store(source, image);
            repository.update(source);
            log.info("[IMAGEGEN SOURCE] imported taskId={} domain={} bytes={}",
                    taskId, source.getSourceDomain(), image.data().length);
        } catch (Exception ex) {
            onImportFailed(source, safeMessage(ex));
            repository.update(source);
            log.warn("[IMAGEGEN SOURCE] import failed taskId={} domain={}: {}",
                    taskId, source.getSourceDomain(), ex.getMessage());
        }
    }

    /** 保存图片到 MinIO 并标记来源就绪。 */
    private void store(ImageGenTaskSource source, ImageSourceFetcher.FetchedImage image) {
        String ext = switch (image.contentType()) {
            case "image/png" -> "png";
            case "image/webp" -> "webp";
            default -> "jpg";
        };
        String day = OffsetDateTime.now().format(DateTimeFormatter.ofPattern("yyyy/MM/dd"));
        String key = "sources/imagegen/tenant-" + source.getTenantId() + "/" + day
                + "/" + source.getTaskId() + "/comparison." + ext;
        minio.putObject(bucket, key, new java.io.ByteArrayInputStream(image.data()),
                image.data().length, image.contentType());
        source.markReady(bucket, key, image.contentType(), sha256(image.data()),
                (long) image.data().length, image.width(), image.height());
    }

    /** 失败状态写入人类可读原因。 */
    private void onImportFailed(ImageGenTaskSource source, String message) {
        source.markFailed(message);
    }

    /** 清理 MinIO 对象；失败仅记录。 */
    private void removeObject(String objectBucket, String key) {
        if (objectBucket == null || key == null) {
            return;
        }
        try {
            minio.remove(objectBucket, key);
        } catch (Exception ex) {
            log.warn("[IMAGEGEN SOURCE] remove object failed bucket={} key={}: {}",
                    objectBucket, key, ex.getMessage());
        }
    }

    /** 来源 URL 只做基础规范化；私网拦截在真正抓取时执行。 */
    private static String normalizeUrl(String value) {
        String raw = value.trim();
        URI uri;
        try {
            uri = URI.create(raw);
        } catch (IllegalArgumentException ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, "来源 URL 格式非法");
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase();
        if (!scheme.equals("http") && !scheme.equals("https")) {
            throw new BizException(ErrorCode.INVALID_PARAM, "来源 URL 仅支持 http/https");
        }
        if (uri.getHost() == null || uri.getHost().isBlank() || uri.getUserInfo() != null) {
            throw new BizException(ErrorCode.INVALID_PARAM, "来源 URL 不合法");
        }
        return uri.toString();
    }

    /** 提取来源域名。 */
    private static String domain(String url) {
        String host = URI.create(url).getHost();
        return host == null ? null : host.toLowerCase();
    }

    /** 限制错误信息长度，避免外部内容撑大响应。 */
    private static String safeMessage(Exception ex) {
        String message = ex.getMessage();
        if (message == null || message.isBlank()) {
            message = "来源对照图导入失败";
        }
        return message.length() > 300 ? message.substring(0, 300) : message;
    }

    /** 计算 sha256。 */
    private static String sha256(byte[] bytes) {
        try {
            return "sha256:" + HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (Exception ex) {
            return null;
        }
    }
}
