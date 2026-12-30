/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.common.minio;

import io.minio.BucketExistsArgs;
import io.minio.GetObjectArgs;
import io.minio.GetObjectResponse;
import io.minio.ListObjectsArgs;
import io.minio.MakeBucketArgs;
import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import io.minio.RemoveObjectArgs;
import io.minio.Result;
import io.minio.StatObjectArgs;
import io.minio.StatObjectResponse;
import io.minio.http.Method;
import io.minio.messages.Item;
import io.minio.messages.Part;

import java.io.InputStream;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * MinIO 兼容（Silo）S3 客户端薄封装。
 *
 * <p>分层：common-minio。提供桶确保、对象上传/下载/删除与元信息查询；
 * 大文件通过 {@code size} 已知大小走流式上传，避免本地落盘。</p>
 */
public class MinioTemplate {

    /** 单次读取的最大字节数（1MiB），防止一次性读入超大对象。 */
    public static final int MAX_CHUNK_BYTES = 1024 * 1024;

    private final MinioClient client;
    private final MinioClient presignClient;
    private final io.minio.MinioAsyncClient asyncClient;
    private final String region;
    private final String accessKey;
    private final String secretKey;
    private final Map<String, MinioClient> publicPresignClients = new ConcurrentHashMap<>();

    public MinioTemplate(MinioProperties properties) {
        this.region = properties.getRegion();
        this.accessKey = properties.getAccessKey();
        this.secretKey = properties.getSecretKey();
        this.client = buildClient(properties.getEndpoint(), region, accessKey, secretKey);
        this.asyncClient = io.minio.MinioAsyncClient.builder()
                .endpoint(properties.getEndpoint())
                .region(region)
                .credentials(accessKey, secretKey)
                .build();
        String pub = properties.getPublicEndpoint();
        if (pub != null && !pub.isBlank()) {
            this.presignClient = buildClient(stripSlash(pub), region, accessKey, secretKey);
        } else {
            this.presignClient = this.client;
        }
    }

    private static MinioClient buildClient(String endpoint, String region, String accessKey, String secretKey) {
        return MinioClient.builder()
                .endpoint(endpoint)
                .region(region)
                .credentials(accessKey, secretKey)
                .build();
    }

    private static String stripSlash(String endpoint) {
        String value = endpoint == null ? "" : endpoint.trim();
        while (value.endsWith("/")) {
            value = value.substring(0, value.length() - 1);
        }
        return value;
    }

    /** 按显式公网 endpoint 获取/缓存预签名客户端；空值回落到启动时配置。 */
    private MinioClient presignClientFor(String publicEndpoint) {
        if (publicEndpoint == null || publicEndpoint.isBlank()) {
            return presignClient;
        }
        String endpoint = stripSlash(publicEndpoint);
        return publicPresignClients.computeIfAbsent(endpoint,
                ep -> buildClient(ep, region, accessKey, secretKey));
    }

    /**
     * 确保桶存在（不存在则创建）。
     *
     * @param bucket 桶名
     */
    public void ensureBucket(String bucket) {
        try {
            if (!client.bucketExists(BucketExistsArgs.builder().bucket(bucket).build())) {
                client.makeBucket(MakeBucketArgs.builder().bucket(bucket).build());
            }
        } catch (Exception ex) {
            throw new IllegalStateException("failed to ensure bucket " + bucket, ex);
        }
    }

    /**
     * 流式上传对象。
     *
     * @param bucket      桶名
     * @param objectKey   对象键
     * @param data        数据流（由调用方负责关闭）
     * @param size        字节数；-1 表示未知
     * @param contentType 内容类型，可空
     */
    public void putObject(String bucket, String objectKey, InputStream data, long size, String contentType) {
        try {
            PutObjectArgs.Builder builder = PutObjectArgs.builder()
                    .bucket(bucket).object(objectKey)
                    .stream(data, size, size < 0 ? 10 * 1024 * 1024 : -1);
            if (contentType != null && !contentType.isBlank()) {
                builder.contentType(contentType);
            }
            client.putObject(builder.build());
        } catch (Exception ex) {
            throw new IllegalStateException("failed to put object " + bucket + "/" + objectKey, ex);
        }
    }

    /**
     * 下载对象。
     *
     * @param bucket    桶名
     * @param objectKey 对象键
     * @return 对象流（由调用方关闭）
     */
    public InputStream getObject(String bucket, String objectKey) {
        try {
            GetObjectResponse response = client.getObject(GetObjectArgs.builder()
                    .bucket(bucket).object(objectKey).build());
            return response;
        } catch (Exception ex) {
            throw new IllegalStateException("failed to get object " + bucket + "/" + objectKey, ex);
        }
    }

    /**
     * 查询对象元信息。
     *
     * @param bucket    桶名
     * @param objectKey 对象键
     * @return 元信息
     */
    public StatObjectResponse stat(String bucket, String objectKey) {
        try {
            return client.statObject(StatObjectArgs.builder()
                    .bucket(bucket).object(objectKey).build());
        } catch (Exception ex) {
            throw new IllegalStateException("failed to stat object " + bucket + "/" + objectKey, ex);
        }
    }

    /**
     * 读取对象的一个字节区间（用于大文件分片预览）。
     *
     * @param bucket    桶名
     * @param objectKey 对象键
     * @param offset    起始偏移（&ge;0）
     * @param length    期望长度（&gt;0，实际不超过 {@link #MAX_CHUNK_BYTES}）
     * @return 区间数据与总量（eof 表示已达对象末尾）
     */
    public RangeResult getRange(String bucket, String objectKey, long offset, long length) {
        if (offset < 0 || length <= 0) {
            throw new IllegalArgumentException("offset must be >=0 and length >0");
        }
        long total = stat(bucket, objectKey).size();
        long[] bounds = chunkBounds(offset, length, total);
        long start = bounds[0];
        long size = bounds[1];
        if (size == 0) {
            return new RangeResult(new byte[0], total, start, true);
        }
        try (InputStream in = client.getObject(GetObjectArgs.builder()
                .bucket(bucket).object(objectKey).offset(start).length(size).build())) {
            byte[] bytes = in.readAllBytes();
            return new RangeResult(bytes, total, start, start + bytes.length >= total);
        } catch (Exception ex) {
            throw new IllegalStateException("failed to read range " + bucket + "/" + objectKey, ex);
        }
    }

    /**
     * 计算实际读取区间：`[min(offset,total), min(offset+length, total)]`，且长度不超过上限。
     *
     * @param offset 起始偏移
     * @param length 期望长度
     * @param total  对象总大小
     * @return `[start, size]`
     */
    static long[] chunkBounds(long offset, long length, long total) {
        long start = Math.min(Math.max(offset, 0), total);
        long want = Math.min(length, MAX_CHUNK_BYTES);
        long size = Math.min(want, Math.max(total - start, 0));
        return new long[]{start, size};
    }

    /**
     * 列出前缀下所有对象。
     *
     * @param bucket 桶名
     * @param prefix 键前缀
     * @return 对象条目（name 为相对前缀名，objectKey 为完整键）
     */
    public List<ObjectEntry> listObjects(String bucket, String prefix) {
        List<ObjectEntry> entries = new ArrayList<>();
        try {
            Iterable<Result<Item>> results = client.listObjects(ListObjectsArgs.builder()
                    .bucket(bucket).prefix(prefix).recursive(true).build());
            for (Result<Item> result : results) {
                Item item = result.get();
                if (item.isDir()) {
                    continue;
                }
                String key = item.objectName();
                String name = key.startsWith(prefix) ? key.substring(prefix.length()) : key;
                entries.add(new ObjectEntry(name.replaceFirst("^/", ""), key, item.size(), item.lastModified()));
            }
        } catch (Exception ex) {
            throw new IllegalStateException("failed to list objects " + bucket + "/" + prefix, ex);
        }
        return entries;
    }

    /**
     * 列出前缀下的**直接子级**（非递归）：子目录 + 文件，供层级浏览懒加载。
     *
     * @param bucket 桶名
     * @param prefix 目录前缀（建议以 `/` 结尾）
     * @return 子级条目（目录 size=0 且 dir=true）
     */
    public List<LevelEntry> listLevel(String bucket, String prefix) {
        List<LevelEntry> entries = new ArrayList<>();
        String base = prefix == null ? "" : prefix;
        try {
            Iterable<Result<Item>> results = client.listObjects(ListObjectsArgs.builder()
                    .bucket(bucket).prefix(base).recursive(false).build());
            for (Result<Item> result : results) {
                Item item = result.get();
                String key = item.objectName();
                if (item.isDir()) {
                    String name = key.substring(base.length());
                    // 目录项以 / 结尾，去尾斜杠作为显示名
                    String clean = name.endsWith("/") ? name.substring(0, name.length() - 1) : name;
                    if (!clean.isEmpty()) {
                        entries.add(new LevelEntry(clean, true, 0, null));
                    }
                    continue;
                }
                String name = key.startsWith(base) ? key.substring(base.length()) : key;
                if (!name.isEmpty()) {
                    entries.add(new LevelEntry(name, false, item.size(), item.lastModified()));
                }
            }
        } catch (Exception ex) {
            throw new IllegalStateException("failed to list level " + bucket + "/" + base, ex);
        }
        return entries;
    }

    /** 层级条目：目录或文件。 */
    public record LevelEntry(String name, boolean dir, long size, ZonedDateTime lastModified) {
        /** 兼容旧调用（无修改时间）。 */
        public LevelEntry(String name, boolean dir, long size) {
            this(name, dir, size, null);
        }
    }

    /**
     * 区间读取结果。
     *
     * @param bytes  实际字节
     * @param total  对象总大小
     * @param offset 实际起始偏移
     * @param eof    是否已到末尾
     */
    public record RangeResult(byte[] bytes, long total, long offset, boolean eof) {
    }

    /**
     * 对象条目。
     *
     * @param name         相对前缀名
     * @param objectKey    完整键
     * @param size         字节数
     * @param lastModified 最后修改时间（可能为空）
     */
    public record ObjectEntry(String name, String objectKey, long size, ZonedDateTime lastModified) {
        /** 兼容旧调用（无修改时间）。 */
        public ObjectEntry(String name, String objectKey, long size) {
            this(name, objectKey, size, null);
        }
    }

    /**
     * 删除对象。
     *
     * @param bucket    桶名
     * @param objectKey 对象键
     */
    public void remove(String bucket, String objectKey) {
        try {
            client.removeObject(RemoveObjectArgs.builder()
                    .bucket(bucket).object(objectKey).build());
        } catch (Exception ex) {
            throw new IllegalStateException("failed to remove object " + bucket + "/" + objectKey, ex);
        }
    }

    /**
     * 解析 s3://bucket/key 形式地址。
     *
     * @param uri s3 地址
     * @return [bucket, key]
     */
    public static String[] parseUri(String uri) {
        if (uri == null || !uri.startsWith("s3://")) {
            throw new IllegalArgumentException("unsupported uri: " + uri);
        }
        String rest = uri.substring("s3://".length());
        int slash = rest.indexOf('/');
        if (slash < 0) {
            throw new IllegalArgumentException("invalid s3 uri: " + uri);
        }
        return new String[]{rest.substring(0, slash), rest.substring(slash + 1)};
    }

    // ---- 浏览器直传（预签名 / 分片） ----

    /** 生成整对象预签名 PUT URL（小文件直传）。 */
    public String presignPut(String bucket, String objectKey, long expirySeconds) {
        return presignPutWith(presignClient, bucket, objectKey, expirySeconds);
    }

    /** 生成浏览器可达公网预签名 PUT URL。 */
    public String presignPutPublic(String bucket, String objectKey, long expirySeconds, String publicEndpoint) {
        return presignPutWith(presignClientFor(publicEndpoint), bucket, objectKey, expirySeconds);
    }

    /** 生成内部服务可达预签名 PUT URL（worker/系统任务使用）。 */
    public String presignPutInternal(String bucket, String objectKey, long expirySeconds) {
        return presignPutWith(client, bucket, objectKey, expirySeconds);
    }

    private String presignPutWith(MinioClient signer, String bucket, String objectKey, long expirySeconds) {
        try {
            return signer.getPresignedObjectUrl(io.minio.GetPresignedObjectUrlArgs.builder()
                    .method(Method.PUT).bucket(bucket).object(objectKey)
                    .expiry((int) Math.min(expirySeconds, 7 * 24 * 3600)).build());
        } catch (Exception ex) {
            throw new IllegalStateException("failed to presign put " + objectKey, ex);
        }
    }

    /** 生成整对象预签名 GET URL（浏览器直读：图像/音视频/PDF 等）。 */
    public String presignGet(String bucket, String objectKey, long expirySeconds) {
        return presignGet(bucket, objectKey, expirySeconds, contentTypeOf(objectKey));
    }

    /** 生成整对象预签名 GET URL，并指定响应 Content-Type（利于浏览器内联渲染）。 */
    public String presignGet(String bucket, String objectKey, long expirySeconds, String contentType) {
        return presignGetWith(presignClient, bucket, objectKey, expirySeconds, contentType);
    }

    /** 生成浏览器可达公网预签名 GET URL。 */
    public String presignGetPublic(String bucket, String objectKey, long expirySeconds, String publicEndpoint) {
        return presignGetWith(presignClientFor(publicEndpoint), bucket, objectKey, expirySeconds,
                contentTypeOf(objectKey));
    }

    /** 生成内部服务可达预签名 GET URL（worker/系统任务使用）。 */
    public String presignGetInternal(String bucket, String objectKey, long expirySeconds) {
        return presignGetWith(client, bucket, objectKey, expirySeconds, contentTypeOf(objectKey));
    }

    private String presignGetWith(MinioClient signer, String bucket, String objectKey,
                                  long expirySeconds, String contentType) {
        try {
            io.minio.GetPresignedObjectUrlArgs.Builder builder =
                    io.minio.GetPresignedObjectUrlArgs.builder()
                            .method(Method.GET).bucket(bucket).object(objectKey)
                            .expiry((int) Math.min(expirySeconds, 7 * 24 * 3600));
            if (contentType != null && !contentType.isBlank()) {
                builder.extraQueryParams(java.util.Map.of("response-content-type", contentType));
            }
            return signer.getPresignedObjectUrl(builder.build());
        } catch (Exception ex) {
            throw new IllegalStateException("failed to presign get " + objectKey, ex);
        }
    }

    /** 依扩展名推断内容类型（用于预签名内联渲染）。 */
    public static String contentTypeOf(String name) {
        String ext = name != null && name.contains(".")
                ? name.substring(name.lastIndexOf('.') + 1).toLowerCase() : "";
        return switch (ext) {
            case "png" -> "image/png";
            case "jpg", "jpeg" -> "image/jpeg";
            case "gif" -> "image/gif";
            case "webp" -> "image/webp";
            case "bmp" -> "image/bmp";
            case "ico" -> "image/x-icon";
            case "avif" -> "image/avif";
            case "tif", "tiff" -> "image/tiff";
            case "svg" -> "image/svg+xml";
            case "pdf" -> "application/pdf";
            case "mp3" -> "audio/mpeg";
            case "wav" -> "audio/wav";
            case "ogg", "oga" -> "audio/ogg";
            case "opus" -> "audio/ogg";
            case "flac" -> "audio/flac";
            case "m4a" -> "audio/mp4";
            case "aac" -> "audio/aac";
            case "mp4", "m4v" -> "video/mp4";
            case "webm" -> "video/webm";
            case "ogv" -> "video/ogg";
            case "mov" -> "video/quicktime";
            case "mkv" -> "video/x-matroska";
            case "json" -> "application/json";
            case "txt", "log", "md", "csv", "tsv" -> "text/plain; charset=utf-8";
            default -> null;
        };
    }

    /** 开启分片上传，返回 uploadId。 */
    public String createMultipart(String bucket, String objectKey) {
        try {
            return asyncClient.createMultipartUploadAsync(bucket, null, objectKey,
                    com.google.common.collect.ArrayListMultimap.create(),
                    com.google.common.collect.ArrayListMultimap.create())
                    .get().result().uploadId();
        } catch (Exception ex) {
            throw new IllegalStateException("failed to create multipart " + objectKey, ex);
        }
    }

    /** 生成某分片预签名 PUT URL。 */
    public String presignPart(String bucket, String objectKey, String uploadId, int partNumber,
                              long expirySeconds) {
        return presignPartWith(presignClient, bucket, objectKey, uploadId, partNumber, expirySeconds);
    }

    /** 生成浏览器可达公网分片预签名 PUT URL。 */
    public String presignPartPublic(String bucket, String objectKey, String uploadId, int partNumber,
                                    long expirySeconds, String publicEndpoint) {
        return presignPartWith(presignClientFor(publicEndpoint), bucket, objectKey, uploadId,
                partNumber, expirySeconds);
    }

    /** 生成内部服务可达分片预签名 PUT URL。 */
    public String presignPartInternal(String bucket, String objectKey, String uploadId, int partNumber,
                                      long expirySeconds) {
        return presignPartWith(client, bucket, objectKey, uploadId, partNumber, expirySeconds);
    }

    private String presignPartWith(MinioClient signer, String bucket, String objectKey, String uploadId,
                                   int partNumber, long expirySeconds) {
        try {
            return signer.getPresignedObjectUrl(io.minio.GetPresignedObjectUrlArgs.builder()
                    .method(Method.PUT).bucket(bucket).object(objectKey)
                    .extraQueryParams(java.util.Map.of("uploadId", uploadId,
                            "partNumber", String.valueOf(partNumber)))
                    .expiry((int) Math.min(expirySeconds, 7 * 24 * 3600)).build());
        } catch (Exception ex) {
            throw new IllegalStateException("failed to presign part " + objectKey, ex);
        }
    }

    /** 完成分片上传。 */
    public void completeMultipart(String bucket, String objectKey, String uploadId,
                                  java.util.Map<Integer, String> parts) {
        try {
            java.util.List<Part> list = new java.util.ArrayList<>();
            parts.forEach((number, etag) -> list.add(new Part(number, etag)));
            asyncClient.completeMultipartUploadAsync(bucket, null, objectKey, uploadId,
                            list.toArray(new Part[0]),
                            com.google.common.collect.ArrayListMultimap.create(),
                            com.google.common.collect.ArrayListMultimap.create())
                    .get();
        } catch (Exception ex) {
            throw new IllegalStateException("failed to complete multipart " + objectKey, ex);
        }
    }

    /** 中止分片上传（清理未完成分片）。 */
    public void abortMultipart(String bucket, String objectKey, String uploadId) {
        try {
            asyncClient.abortMultipartUploadAsync(bucket, null, objectKey, uploadId,
                            com.google.common.collect.ArrayListMultimap.create(),
                            com.google.common.collect.ArrayListMultimap.create())
                    .get();
        } catch (Exception ex) {
            throw new IllegalStateException("failed to abort multipart " + objectKey, ex);
        }
    }
}
