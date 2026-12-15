/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.infrastructure.rpc;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.image.app.port.RegistryTransfer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/** OCI Registry v2 传输实现（基本认证 + Bearer token，支持不同端点）。 */
@Component
public class HttpRegistryTransfer implements RegistryTransfer {

    private static final Logger log = LoggerFactory.getLogger(HttpRegistryTransfer.class);

    private static final String ACCEPT = String.join(",",
            "application/vnd.oci.image.index.v1+json",
            "application/vnd.docker.distribution.manifest.list.v2+json",
            "application/vnd.oci.image.manifest.v1+json",
            "application/vnd.docker.distribution.manifest.v2+json");

    private final Map<String, RestClient> clients = new ConcurrentHashMap<>();
    private final Map<String, String> tokens = new ConcurrentHashMap<>();
    private final JdkClientHttpRequestFactory requestFactory = timeouts();
    private final HttpClient raw = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15))
            .version(HttpClient.Version.HTTP_1_1).build();
    private final UploadSessionStore sessions;
    private final com.maas.image.domain.repository.BlobUploadSessionRepository uploadSessions;

    public HttpRegistryTransfer(UploadSessionStore sessions,
                                com.maas.image.domain.repository.BlobUploadSessionRepository uploadSessions) {
        this.sessions = sessions;
        this.uploadSessions = uploadSessions;
    }

    /** JDK HttpClient 工厂：原生支持 PATCH（HttpURLConnection 不支持），用于 OCI 上传。 */
    private static JdkClientHttpRequestFactory timeouts() {
        java.net.http.HttpClient httpClient = java.net.http.HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(15)).build();
        JdkClientHttpRequestFactory f = new JdkClientHttpRequestFactory(httpClient);
        f.setReadTimeout(Duration.ofMinutes(2));
        return f;
    }

    @Override
    public Optional<String> resolveDigest(Endpoint endpoint, String repository, String reference) {
        try {
            ResponseEntity<Void> resp = attempt(endpoint, repository, rc -> rc.method(HttpMethod.HEAD)
                    .uri(uri(endpoint, "/v2/" + repository + "/manifests/" + reference))
                    .header(HttpHeaders.ACCEPT, ACCEPT)
                    .retrieve().toBodilessEntity());
            return Optional.ofNullable(resp.getHeaders().getFirst("Docker-Content-Digest"));
        } catch (Exception ex) {  // noqa: BLE001
            log.warn("[IMAGE MIRROR] resolve digest failed {}/{}: {}", endpoint.baseUrl(), reference, ex.getMessage());
            return Optional.empty();
        }
    }

    @Override
    public Optional<Manifest> getManifest(Endpoint endpoint, String repository, String reference) {
        try {
            String url = endpoint.baseUrl() + "/v2/" + repository + "/manifests/" + reference;
            HttpResponse<byte[]> resp = rawSend(endpoint, repository, url, null);
            if (resp.statusCode() == 401) {
                String token = fetchToken(endpoint, repository, parseHeaders(resp));
                if (token != null) {
                    tokens.put(tokenKey(endpoint, repository), token);
                    resp = rawSend(endpoint, repository, url, token);
                }
            }
            if (resp.statusCode() / 100 != 2) {
                return Optional.empty();
            }
            String contentType = resp.headers().firstValue("content-type").orElse(null);
            String digest = resp.headers().firstValue("docker-content-digest").orElse(null);
            return Optional.of(new Manifest(contentType, digest, resp.body()));
        } catch (Exception ex) {  // noqa: BLE001
            log.warn("[IMAGE MIRROR] get manifest failed {}/{}: {}", endpoint.baseUrl(), reference, ex.getMessage());
            return Optional.empty();
        }
    }

    /** 原始 GET（JDK HttpClient，不解析 Content-Type）。 */
    private HttpResponse<byte[]> rawSend(Endpoint endpoint, String repository, String url, String bearer) throws Exception {
        java.net.http.HttpRequest.Builder b = java.net.http.HttpRequest.newBuilder()
                .uri(URI.create(url)).timeout(Duration.ofSeconds(30)).header(HttpHeaders.ACCEPT, ACCEPT);
        if (bearer != null && !bearer.isBlank()) {
            b.header(HttpHeaders.AUTHORIZATION, "Bearer " + bearer);
        } else if ((endpoint.username() != null && !endpoint.username().isBlank())
                || (endpoint.password() != null && !endpoint.password().isBlank())) {
            String basic = java.util.Base64.getEncoder().encodeToString(
                    ((endpoint.username() == null ? "" : endpoint.username()) + ":"
                            + (endpoint.password() == null ? "" : endpoint.password())).getBytes(StandardCharsets.UTF_8));
            b.header(HttpHeaders.AUTHORIZATION, "Basic " + basic);
        }
        return raw.send(b.GET().build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    /** HttpResponse 头转 HttpHeaders（供 fetchToken 复用）。 */
    private HttpHeaders parseHeaders(HttpResponse<?> resp) {
        HttpHeaders headers = new HttpHeaders();
        resp.headers().firstValue(HttpHeaders.WWW_AUTHENTICATE)
                .ifPresent(v -> headers.add(HttpHeaders.WWW_AUTHENTICATE, v));
        return headers;
    }

    @Override
    public Optional<byte[]> getBlob(Endpoint endpoint, String repository, String digest) {
        try {
            return rawGetBytes(endpoint, repository, "/v2/" + repository + "/blobs/" + digest);
        } catch (Exception ex) {  // noqa: BLE001
            log.warn("[IMAGE MIRROR] get blob failed {}/{}: {}", endpoint.baseUrl(), digest, ex.getMessage());
            return Optional.empty();
        }
    }

    /** 原始 GET（JDK HttpClient，含 401/重定向处理），返回字节。 */
    private Optional<byte[]> rawGetBytes(Endpoint endpoint, String repository, String path) throws Exception {
        String url = endpoint.baseUrl() + path;
        HttpResponse<byte[]> resp = rawSend(endpoint, repository, url,
                tokens.get(tokenKey(endpoint, repository)));
        if (resp.statusCode() == 401) {
            String token = fetchToken(endpoint, repository, parseHeaders(resp));
            if (token != null) {
                tokens.put(tokenKey(endpoint, repository), token);
                resp = rawSend(endpoint, repository, url, token);
            }
        }
        if (resp.statusCode() / 100 == 3) {
            String location = resp.headers().firstValue("location").orElse(null);
            if (location != null) {
                HttpResponse<byte[]> redirected = raw.send(
                        java.net.http.HttpRequest.newBuilder().uri(URI.create(location))
                                .timeout(Duration.ofSeconds(120)).GET().build(),
                        HttpResponse.BodyHandlers.ofByteArray());
                return redirected.statusCode() / 100 == 2 ? Optional.of(redirected.body()) : Optional.empty();
            }
        }
        return resp.statusCode() / 100 == 2 ? Optional.of(resp.body()) : Optional.empty();
    }

    /** 单 blob 下载最大重连次数（上游长连接可能被中途关闭）。 */
    private static final int MAX_DOWNLOAD_ATTEMPTS = 60;

    @Override
    public boolean copyBlob(Endpoint source, String srcRepo, String digest, Endpoint target, String dstRepo,
                            BlobProgressListener listener) {
        if (blobExists(target, dstRepo, digest)) {
            uploadSessions.delete(target.baseUrl(), dstRepo, digest);
            return false;
        }
        // 同 registry 跨仓库复用（零拷贝）
        if (source.baseUrl().equals(target.baseUrl()) && mountBlob(target, dstRepo, digest, srcRepo)) {
            if (listener != null) {
                listener.onProgress(digest, 0);
            }
            return false;
        }
        String registry = target.baseUrl();
        long offset = 0;
        String location = null;
        com.maas.image.domain.vo.BlobUploadSession sess = uploadSessions.find(registry, dstRepo, digest).orElse(null);
        if (sess != null && sess.location() != null) {
            long server = serverOffset(target, sess.location());
            // GET 查询偏移不被支持时，信任 DB 持久化偏移继续（跨节点续传）
            location = sess.location();
            offset = server >= 0 ? server : sess.offset();
        }
        try {
            if (location == null) {
                location = createUpload(target, dstRepo);
                offset = 0;
                uploadSessions.upsert(registry, dstRepo, digest, location, 0);
            }
            int attempts = 0;
            while (true) {
                long start = offset;
                try {
                    HttpResponse<InputStream> resp = sourceBlobStream(source, srcRepo, digest, start);
                    int code = resp.statusCode();
                    if (code != 206 && code != 200) {
                        throw new IllegalStateException("blob fetch status=" + code + " digest=" + digest);
                    }
                    if (code == 200 && start > 0) {
                        // 源不支持 Range：放弃已有目标会话，从 0 重来
                        resp.body().close();
                        uploadSessions.delete(registry, dstRepo, digest);
                        location = createUpload(target, dstRepo);
                        offset = 0;
                        uploadSessions.upsert(registry, dstRepo, digest, location, 0);
                        continue;
                    }
                    long cur = code == 206 ? start : 0;
                    log.info("[IMAGE MIRROR] stream {} resumeFrom={} status={}", digest, cur, code);
                    try (InputStream in = resp.body()) {
                        byte[] buf = new byte[CHUNK_SIZE];
                        int n;
                        while ((n = in.read(buf)) > 0) {
                            byte[] chunk = n == buf.length ? buf : java.util.Arrays.copyOf(buf, n);
                            location = patchChunk(target, location, cur, chunk);
                            cur += n;
                            offset = cur;
                            uploadSessions.upsert(registry, dstRepo, digest, location, offset);
                            if (listener != null) {
                                listener.onProgress(digest, offset);
                            }
                        }
                    }
                    break;
                } catch (Exception ex) {  // noqa: BLE001
                    log.warn("[IMAGE MIRROR] stream interrupted {} attempt={} offset={}: {}",
                            digest, attempts, offset, ex.getMessage());
                    if (++attempts >= MAX_DOWNLOAD_ATTEMPTS) {
                        throw ex;
                    }
                    sleepBackoff(attempts);
                    long server = serverOffset(target, location);
                    boolean invalid = ex instanceof org.springframework.web.client.HttpClientErrorException he
                            && (he.getStatusCode().value() == 404 || he.getStatusCode().value() == 416);
                    if (invalid) {
                        uploadSessions.delete(registry, dstRepo, digest);
                        location = createUpload(target, dstRepo);
                        offset = 0;
                        uploadSessions.upsert(registry, dstRepo, digest, location, 0);
                    } else if (server >= 0) {
                        offset = server;
                    } else {
                        com.maas.image.domain.vo.BlobUploadSession cur =
                                uploadSessions.find(registry, dstRepo, digest).orElse(null);
                        offset = cur != null ? cur.offset() : offset;
                    }
                }
            }
            finalizeUpload(target, location, digest);
            uploadSessions.delete(registry, dstRepo, digest);
            return true;
        } catch (RuntimeException ex) {
            throw ex;
        } catch (Exception ex) {  // noqa: BLE001
            throw new IllegalStateException("copy blob failed: " + digest + ": " + ex.getMessage(), ex);
        }
    }

    /** 创建分块上传会话，返回 Location。 */
    private String createUpload(Endpoint target, String repository) {
        ResponseEntity<Void> resp = client(target, null).post()
                .uri(uri(target, "/v2/" + repository + "/blobs/uploads/"))
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .retrieve().toBodilessEntity();
        String location = resp.getHeaders().getFirst(HttpHeaders.LOCATION);
        if (location == null) {
            throw new IllegalStateException("blob upload missing Location");
        }
        return location;
    }

    /** 分块 PATCH，返回（可能更新的）Location。 */
    private String patchChunk(Endpoint target, String location, long offset, byte[] chunk) {
        String range = offset + "-" + (offset + chunk.length - 1);
        ResponseEntity<Void> patch = client(target, null).method(HttpMethod.PATCH)
                .uri(URI.create(absolutize(target, location)))
                .header(HttpHeaders.CONTENT_RANGE, range)
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .body(chunk)
                .retrieve().toBodilessEntity();
        String next = patch.getHeaders().getFirst(HttpHeaders.LOCATION);
        return next != null ? next : location;
    }

    /** PUT 收尾（registry 校验 digest）。 */
    private void finalizeUpload(Endpoint target, String location, String digest) {
        client(target, null).put()
                .uri(URI.create(absolutize(target, location)
                        + (location.contains("?") ? "&" : "?") + "digest=" + digest))
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .retrieve().toBodilessEntity();
    }

    /** 打开上游 blob 流（Range 续传 + 401/重定向）。 */
    private HttpResponse<InputStream> sourceBlobStream(Endpoint source, String srcRepo, String digest, long start)
            throws Exception {
        String url = source.baseUrl() + "/v2/" + srcRepo + "/blobs/" + digest;
        String range = start > 0 ? "bytes=" + start + "-" : null;
        HttpResponse<InputStream> resp = rawStream(source, srcRepo, url,
                tokens.get(tokenKey(source, srcRepo)), range);
        if (resp.statusCode() == 401) {
            String token = fetchToken(source, srcRepo, parseHeaders(resp));
            if (token != null) {
                tokens.put(tokenKey(source, srcRepo), token);
                resp = rawStream(source, srcRepo, url, token, range);
            }
        }
        if (resp.statusCode() / 100 == 3) {
            String loc = resp.headers().firstValue("location").orElse(null);
            if (loc != null) {
                resp = raw.send(redirectRequest(source, srcRepo, url, loc, range),
                        HttpResponse.BodyHandlers.ofInputStream());
            }
        }
        return resp;
    }

    /** 重连退避。 */
    private void sleepBackoff(int attempt) {
        try {
            Thread.sleep(Math.min(10_000L, 1_000L * attempt));
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        }
    }

    /** 计算文件 SHA-256。 */
    private String sha256Of(Path file) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            try (InputStream in = Files.newInputStream(file)) {
                byte[] buf = new byte[1 << 20];
                int n;
                while ((n = in.read(buf)) > 0) {
                    md.update(buf, 0, n);
                }
            }
            return "sha256:" + HexFormat.of().formatHex(md.digest());
        } catch (Exception ex) {  // noqa: BLE001
            return "";
        }
    }

    /** 校验整文件 digest。 */
    private void verifyDigest(Path file, String digest) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream in = Files.newInputStream(file)) {
            byte[] buf = new byte[1 << 20];
            int n;
            while ((n = in.read(buf)) > 0) {
                md.update(buf, 0, n);
            }
        }
        String actual = "sha256:" + HexFormat.of().formatHex(md.digest());
        if (!digest.equals(actual)) {
            throw new IllegalStateException("blob digest mismatch: " + digest + " != " + actual);
        }
    }

    /** 重定向请求（保留 Range；仅同主机时附带鉴权）。 */
    private java.net.http.HttpRequest redirectRequest(Endpoint source, String srcRepo, String originalUrl,
                                                      String location, String range) {
        java.net.http.HttpRequest.Builder rb = java.net.http.HttpRequest.newBuilder()
                .uri(URI.create(location)).timeout(STREAM_TIMEOUT).GET();
        if (range != null) {
            rb.header("Range", range);
        }
        String oh = URI.create(originalUrl).getHost();
        String lh = URI.create(location).getHost();
        if (oh != null && oh.equals(lh)) {
            String bearer = tokens.get(tokenKey(source, srcRepo));
            if (bearer != null && !bearer.isBlank()) {
                rb.header(HttpHeaders.AUTHORIZATION, "Bearer " + bearer);
            } else if ((source.username() != null && !source.username().isBlank())
                    || (source.password() != null && !source.password().isBlank())) {
                String basic = java.util.Base64.getEncoder().encodeToString(
                        ((source.username() == null ? "" : source.username()) + ":"
                                + (source.password() == null ? "" : source.password()))
                                .getBytes(StandardCharsets.UTF_8));
                rb.header(HttpHeaders.AUTHORIZATION, "Basic " + basic);
            }
        }
        return rb.build();
    }

    /** 原始流式 GET（含 Basic/Bearer 鉴权与可选 Range）。 */
    private HttpResponse<InputStream> rawStream(Endpoint endpoint, String repository, String url, String bearer,
                                                String range) throws Exception {
        java.net.http.HttpRequest.Builder b = java.net.http.HttpRequest.newBuilder()
                .uri(URI.create(url)).timeout(STREAM_TIMEOUT);
        if (bearer != null && !bearer.isBlank()) {
            b.header(HttpHeaders.AUTHORIZATION, "Bearer " + bearer);
        } else if ((endpoint.username() != null && !endpoint.username().isBlank())
                || (endpoint.password() != null && !endpoint.password().isBlank())) {
            String basic = java.util.Base64.getEncoder().encodeToString(
                    ((endpoint.username() == null ? "" : endpoint.username()) + ":"
                            + (endpoint.password() == null ? "" : endpoint.password())).getBytes(StandardCharsets.UTF_8));
            b.header(HttpHeaders.AUTHORIZATION, "Basic " + basic);
        }
        if (range != null) {
            b.header("Range", range);
        }
        return raw.send(b.GET().build(), HttpResponse.BodyHandlers.ofInputStream());
    }

    @Override
    public boolean mountBlob(Endpoint target, String repository, String digest, String fromRepository) {
        if (fromRepository == null || fromRepository.isBlank()) {
            return false;
        }
        try {
            ResponseEntity<Void> resp = client(target, null).post()
                    .uri(uri(target, "/v2/" + repository + "/blobs/uploads/?mount=" + digest
                            + "&from=" + fromRepository))
                    .retrieve().toBodilessEntity();
            return resp.getStatusCode().value() == 201;
        } catch (Exception ex) {  // noqa: BLE001
            log.debug("[IMAGE MIRROR] mount failed {} <- {}: {}", repository, fromRepository, ex.getMessage());
            return false;
        }
    }

    /** 分块大小（16MB，减少大镜像 PATCH 次数）。 */
    private static final int CHUNK_SIZE = 16 << 20;

    /** 大层流式下载/重定向超时（JDK HttpClient 的请求超时对流式读取生效，需足够大）。 */
    private static final Duration STREAM_TIMEOUT = Duration.ofHours(6);

    /**
     * 上传本地文件为 blob：分块 PATCH（可续传，会话/偏移按 registry|repo|digest 持久化）。
     * 遇到 416/404（会话失效/偏移不符）丢弃会话从 0 重传一次。
     */
    private void uploadFile(Endpoint endpoint, String repository, String digest, Path file) {
        try {
            doUpload(endpoint, repository, digest, file);
        } catch (RestartUploadException ex) {
            log.warn("[IMAGE UPLOAD] session reset, retry from scratch {} {}: {}", repository, digest,
                    ex.getMessage());
            sessions.clear(endpoint.baseUrl(), repository, digest);
            doUpload(endpoint, repository, digest, file);
        }
    }

    /** 单次上传流程：校验/恢复会话 → 分块 PATCH → PUT 收尾。 */
    private void doUpload(Endpoint endpoint, String repository, String digest, Path file) {
        String registry = endpoint.baseUrl();
        String location = null;
        long offset = 0;
        long size;
        try {
            size = Files.size(file);
        } catch (Exception ex) {  // noqa: BLE001
            throw new IllegalStateException("read blob size failed: " + digest + ": " + ex.getMessage(), ex);
        }
        UploadSessionStore.Session prior = sessions.load(registry, repository, digest).orElse(null);
        if (prior != null && prior.offset() <= size) {
            long serverOffset = serverOffset(endpoint, prior.location());
            if (serverOffset >= 0 && serverOffset <= size) {
                location = prior.location();
                offset = serverOffset;
                sessions.save(registry, repository, digest, location, offset);
            } else {
                sessions.clear(registry, repository, digest);
            }
        } else if (prior != null) {
            sessions.clear(registry, repository, digest);
        }
        try {
            if (location == null) {
                ResponseEntity<Void> resp = client(endpoint, null).post()
                        .uri(uri(endpoint, "/v2/" + repository + "/blobs/uploads/"))
                        .contentType(MediaType.APPLICATION_OCTET_STREAM)
                        .retrieve().toBodilessEntity();
                location = resp.getHeaders().getFirst(HttpHeaders.LOCATION);
                if (location == null) {
                    throw new IllegalStateException("blob upload missing Location");
                }
                offset = 0;
                sessions.save(registry, repository, digest, location, offset);
            }
            try (java.io.RandomAccessFile raf = new java.io.RandomAccessFile(file.toFile(), "r")) {
                raf.seek(offset);
                byte[] buf = new byte[CHUNK_SIZE];
                while (offset < size) {
                    int n = raf.read(buf, 0, (int) Math.min(buf.length, size - offset));
                    if (n <= 0) {
                        break;
                    }
                    String range = offset + "-" + (offset + n - 1);
                    try {
                        ResponseEntity<Void> patch = client(endpoint, null).method(HttpMethod.PATCH)
                                .uri(URI.create(absolutize(endpoint, location)))
                                .header(HttpHeaders.CONTENT_RANGE, range)
                                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                                .body(java.util.Arrays.copyOfRange(buf, 0, n))
                                .retrieve().toBodilessEntity();
                        String next = patch.getHeaders().getFirst(HttpHeaders.LOCATION);
                        if (next != null) {
                            location = next;
                        }
                        offset += n;
                        sessions.save(registry, repository, digest, location, offset);
                    } catch (org.springframework.web.client.HttpClientErrorException ex) {
                        int code = ex.getStatusCode().value();
                        if (code == 416 || code == 404) {
                            throw new RestartUploadException("PATCH " + code);
                        }
                        throw ex;
                    }
                }
            }
            client(endpoint, null).put()
                    .uri(URI.create(absolutize(endpoint, location)
                            + (location.contains("?") ? "&" : "?") + "digest=" + digest))
                    .contentType(MediaType.APPLICATION_OCTET_STREAM)
                    .retrieve().toBodilessEntity();
            sessions.clear(registry, repository, digest);
        } catch (RestartUploadException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw ex;
        } catch (Exception ex) {  // noqa: BLE001
            throw new IllegalStateException("upload blob failed: " + digest + ": " + ex.getMessage(), ex);
        }
    }

    /** 查询服务端已接收偏移（Range 头）；无法确认返回 -1。 */
    private long serverOffset(Endpoint endpoint, String location) {
        try {
            java.net.http.HttpRequest.Builder b = java.net.http.HttpRequest.newBuilder()
                    .uri(URI.create(absolutize(endpoint, location)))
                    .timeout(Duration.ofSeconds(30)).GET();
            addAuth(endpoint, null, b);
            HttpResponse<byte[]> resp = raw.send(b.build(), HttpResponse.BodyHandlers.ofByteArray());
            if (resp.statusCode() == 404) {
                return -1;
            }
            if (resp.statusCode() / 100 != 2) {
                return -1;
            }
            String range = resp.headers().firstValue("range").orElse(null);
            if (range == null) {
                return 0;
            }
            int dash = range.indexOf('-');
            if (dash < 0) {
                return 0;
            }
            return Long.parseLong(range.substring(dash + 1)) + 1;
        } catch (Exception ex) {  // noqa: BLE001
            log.debug("[IMAGE UPLOAD] server offset probe failed {}: {}", location, ex.getMessage());
            return -1;
        }
    }

    /** 添加鉴权头（Bearer 优先，否则 Basic）。 */
    private void addAuth(Endpoint endpoint, String bearer, java.net.http.HttpRequest.Builder b) {
        if (bearer != null && !bearer.isBlank()) {
            b.header(HttpHeaders.AUTHORIZATION, "Bearer " + bearer);
        } else if ((endpoint.username() != null && !endpoint.username().isBlank())
                || (endpoint.password() != null && !endpoint.password().isBlank())) {
            String basic = java.util.Base64.getEncoder().encodeToString(
                    ((endpoint.username() == null ? "" : endpoint.username()) + ":"
                            + (endpoint.password() == null ? "" : endpoint.password())).getBytes(StandardCharsets.UTF_8));
            b.header(HttpHeaders.AUTHORIZATION, "Basic " + basic);
        }
    }

    /** Location 可能为相对路径，补全为绝对 URL。 */
    private String absolutize(Endpoint endpoint, String location) {
        return location.startsWith("http") ? location : endpoint.baseUrl() + location;
    }

    /** 会话失效需从 0 重传的内部信号。 */
    private static final class RestartUploadException extends RuntimeException {
        RestartUploadException(String message) {
            super(message);
        }
    }

    @Override
    public boolean blobExists(Endpoint endpoint, String repository, String digest) {
        try {
            attempt(endpoint, repository, rc -> rc.method(HttpMethod.HEAD)
                    .uri(uri(endpoint, "/v2/" + repository + "/blobs/" + digest))
                    .retrieve().toBodilessEntity());
            return true;
        } catch (Exception ex) {  // noqa: BLE001
            return false;
        }
    }

    @Override
    public void putBlob(Endpoint endpoint, String repository, String digest, byte[] data) {
        RestClient rc = client(endpoint, null);
        ResponseEntity<Void> resp = rc.post()
                .uri(uri(endpoint, "/v2/" + repository + "/blobs/uploads/?digest=" + digest))
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .body(data)
                .retrieve().toBodilessEntity();
        if (resp.getStatusCode().value() == 202) {
            String location = resp.getHeaders().getFirst(HttpHeaders.LOCATION);
            if (location == null) {
                throw new IllegalStateException("blob upload missing Location");
            }
            String sep = location.contains("?") ? "&" : "?";
            rc.put().uri(URI.create(location + sep + "digest=" + digest))
                    .contentType(MediaType.APPLICATION_OCTET_STREAM)
                    .body(data)
                    .retrieve().toBodilessEntity();
        }
    }

    @Override
    public void putManifest(Endpoint endpoint, String repository, String reference, String mediaType, byte[] body) {
        client(endpoint, null).put()
                .uri(uri(endpoint, "/v2/" + repository + "/manifests/" + reference))
                .contentType(mediaType == null ? MediaType.APPLICATION_JSON : MediaType.parseMediaType(mediaType))
                .body(body)
                .retrieve().toBodilessEntity();
    }

    @Override
    public boolean deleteManifest(Endpoint endpoint, String repository, String reference) {
        try {
            attempt(endpoint, repository, rc -> rc.method(HttpMethod.DELETE)
                    .uri(uri(endpoint, "/v2/" + repository + "/manifests/" + reference))
                    .retrieve().toBodilessEntity());
            return true;
        } catch (Exception ex) {  // noqa: BLE001 - 不存在/无权限时忽略
            log.debug("[IMAGE MIRROR] delete manifest {}/{} failed: {}", repository, reference, ex.getMessage());
            return false;
        }
    }

    /** 执行请求；401 Bearer 挑战时获取匿名 token 重试一次。 */
    private <T> T attempt(Endpoint endpoint, String repository, Function<RestClient, T> fn) {
        try {
            return fn.apply(client(endpoint, tokens.get(tokenKey(endpoint, repository))));
        } catch (HttpClientErrorException ex) {
            if (ex.getStatusCode().value() != 401) {
                throw ex;
            }
            String token = fetchToken(endpoint, repository, ex.getResponseHeaders());
            if (token == null) {
                throw ex;
            }
            tokens.put(tokenKey(endpoint, repository), token);
            return fn.apply(client(endpoint, token));
        }
    }

    private String tokenKey(Endpoint endpoint, String repository) {
        return endpoint.baseUrl() + "|" + repository;
    }

    /** 解析 WWW-Authenticate 并获取匿名 token。 */
    private String fetchToken(Endpoint endpoint, String repository, HttpHeaders headers) {
        String challenge = headers == null ? null : headers.getFirst(HttpHeaders.WWW_AUTHENTICATE);
        if (challenge == null || !challenge.toLowerCase().startsWith("bearer")) {
            return null;
        }
        Map<String, String> params = parseChallenge(challenge);
        String realm = params.get("realm");
        if (realm == null) {
            return null;
        }
        String service = params.getOrDefault("service", "");
        String scope = params.getOrDefault("scope", "repository:" + repository + ":pull");
        String url = realm + (realm.contains("?") ? "&" : "?") + "service=" + encode(service) + "&scope=" + encode(scope);
        try {
            @SuppressWarnings("unchecked")
            Map<String, Object> body = RestClient.builder().requestFactory(requestFactory).build()
                    .get().uri(URI.create(url)).retrieve().toEntity(Map.class).getBody();
            if (body == null) {
                return null;
            }
            Object token = body.get("token") != null ? body.get("token") : body.get("access_token");
            return token == null ? null : String.valueOf(token);
        } catch (Exception ex) {  // noqa: BLE001
            log.warn("[IMAGE MIRROR] token fetch failed {}: {}", realm, ex.getMessage());
            return null;
        }
    }

    private Map<String, String> parseChallenge(String challenge) {
        Map<String, String> params = new HashMap<>();
        String body = challenge.substring(challenge.indexOf(' ') + 1);
        for (String part : body.split(",")) {
            int eq = part.indexOf('=');
            if (eq < 0) {
                continue;
            }
            String key = part.substring(0, eq).trim().toLowerCase();
            String value = part.substring(eq + 1).trim().replace("\"", "");
            params.put(key, value);
        }
        return params;
    }

    private RestClient client(Endpoint endpoint, String bearer) {
        String key = endpoint.baseUrl() + "|" + endpoint.username() + "|" + (bearer == null ? "" : bearer);
        return clients.computeIfAbsent(key, k -> {
            RestClient.Builder builder = RestClient.builder().requestFactory(requestFactory).baseUrl(endpoint.baseUrl());
            if (bearer != null && !bearer.isBlank()) {
                builder.defaultHeaders(h -> h.setBearerAuth(bearer));
            } else if ((endpoint.username() != null && !endpoint.username().isBlank())
                    || (endpoint.password() != null && !endpoint.password().isBlank())) {
                builder.defaultHeaders(h -> h.setBasicAuth(
                        endpoint.username() == null ? "" : endpoint.username(),
                        endpoint.password() == null ? "" : endpoint.password()));
            }
            return builder.build();
        });
    }

    private URI uri(Endpoint endpoint, String path) {
        return URI.create(endpoint.baseUrl() + path);
    }

    private static String encode(String v) {
        return URLEncoder.encode(v == null ? "" : v, StandardCharsets.UTF_8);
    }
}
