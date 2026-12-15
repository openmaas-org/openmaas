/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.infrastructure.rpc;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.maas.image.app.port.RegistryTransfer;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;

/** OCI 分块上传：POST 创建 + 多块 PATCH + PUT 收尾（PATCH 支持回归）。 */
class HttpRegistryTransferUploadTest {

    private HttpServer source;
    private HttpServer target;

    @TempDir
    Path sessionDir;

    @AfterEach
    void tearDown() {
        if (source != null) {
            source.stop(0);
        }
        if (target != null) {
            target.stop(0);
        }
    }

    @Test
    void chunkedUploadAssemblesBlobViaPatch() throws Exception {
        byte[] content = new byte[5 << 20];
        for (int i = 0; i < content.length; i++) {
            content[i] = (byte) (i % 251);
        }
        String digest = "sha256:" + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));

        source = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        source.createContext("/v2/src/repo/blobs/", ex -> {
            ex.sendResponseHeaders(200, content.length);
            try (OutputStream os = ex.getResponseBody()) {
                os.write(content);
            }
        });
        source.start();

        ByteArrayOutputStream assembled = new ByteArrayOutputStream();
        AtomicReference<String> putDigest = new AtomicReference<>();
        AtomicLong patchCalls = new AtomicLong();
        target = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        target.createContext("/v2/dst/repo/blobs/", ex -> handleTarget(ex, assembled, putDigest, patchCalls));
        target.start();

        RegistryTransfer.Endpoint src = new RegistryTransfer.Endpoint(
                "http://127.0.0.1:" + source.getAddress().getPort(), null, null);
        RegistryTransfer.Endpoint dst = new RegistryTransfer.Endpoint(
                "http://127.0.0.1:" + target.getAddress().getPort(), null, null);

        HttpRegistryTransfer transfer = new HttpRegistryTransfer(new UploadSessionStore(sessionDir.toString()),
                new InMemoryUploadSessions());
        boolean copied = transfer.copyBlob(src, "src/repo", digest, dst, "dst/repo", (d, b) -> { });

        assertTrue(copied, "应实际复制（目标不存在）");
        assertTrue(patchCalls.get() >= 1, "应使用 PATCH 分块上传");
        assertEquals(digest, putDigest.get(), "PUT 收尾应带正确 digest");
        assertArrayEquals(content, assembled.toByteArray(), "分块拼装内容应与源一致");
    }

    @Test
    void patch416ResetsSessionAndRetries() throws Exception {
        byte[] content = new byte[2 << 20];
        for (int i = 0; i < content.length; i++) {
            content[i] = (byte) (i % 97);
        }
        String digest = "sha256:" + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));

        source = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        source.createContext("/v2/src/repo/blobs/", ex -> {
            ex.sendResponseHeaders(200, content.length);
            try (OutputStream os = ex.getResponseBody()) {
                os.write(content);
            }
        });
        source.start();

        ByteArrayOutputStream assembled = new ByteArrayOutputStream();
        AtomicInteger patchCalls = new AtomicInteger();
        AtomicInteger failNext = new AtomicInteger(1);
        AtomicReference<String> putDigest = new AtomicReference<>();
        target = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        target.createContext("/v2/dst/repo/blobs/", ex -> {
            String method = ex.getRequestMethod();
            if ("HEAD".equals(method)) {
                ex.sendResponseHeaders(404, -1);
            } else if ("POST".equals(method)) {
                ex.getResponseHeaders().add("Location", "/v2/dst/repo/blobs/uploads/u2");
                ex.sendResponseHeaders(202, -1);
            } else if ("PATCH".equals(method)) {
                patchCalls.incrementAndGet();
                if (failNext.getAndDecrement() > 0) {
                    ex.sendResponseHeaders(416, -1);
                } else {
                    ex.getRequestBody().transferTo(assembled);
                    ex.getResponseHeaders().add("Location", "/v2/dst/repo/blobs/uploads/u2");
                    ex.sendResponseHeaders(202, -1);
                }
            } else if ("PUT".equals(method)) {
                String query = ex.getRequestURI().getRawQuery();
                if (query != null && query.startsWith("digest=")) {
                    putDigest.set(query.substring("digest=".length()));
                }
                ex.sendResponseHeaders(201, -1);
            } else {
                ex.sendResponseHeaders(405, -1);
            }
            ex.close();
        });
        target.start();

        RegistryTransfer.Endpoint src = new RegistryTransfer.Endpoint(
                "http://127.0.0.1:" + source.getAddress().getPort(), null, null);
        RegistryTransfer.Endpoint dst = new RegistryTransfer.Endpoint(
                "http://127.0.0.1:" + target.getAddress().getPort(), null, null);

        HttpRegistryTransfer transfer = new HttpRegistryTransfer(new UploadSessionStore(sessionDir.toString()),
                new InMemoryUploadSessions());
        boolean copied = transfer.copyBlob(src, "src/repo", digest, dst, "dst/repo", (d, b) -> { });

        assertTrue(copied, "416 后应重传成功");
        assertTrue(patchCalls.get() >= 2, "应发生两次 PATCH（首次 416 + 重传）");
        assertEquals(digest, putDigest.get(), "重传后 PUT digest 正确");
        assertArrayEquals(content, assembled.toByteArray(), "重传内容应与源一致");
    }

    /** 内存版上传会话仓储（测试用）。 */
    static class InMemoryUploadSessions implements com.maas.image.domain.repository.BlobUploadSessionRepository {
        private final java.util.Map<String, com.maas.image.domain.vo.BlobUploadSession> map =
                new java.util.concurrent.ConcurrentHashMap<>();

        private String key(String r, String repo, String d) {
            return r + "|" + repo + "|" + d;
        }

        public java.util.Optional<com.maas.image.domain.vo.BlobUploadSession> find(String r, String repo, String d) {
            return java.util.Optional.ofNullable(map.get(key(r, repo, d)));
        }

        public void upsert(String r, String repo, String d, String location, long offset) {
            map.put(key(r, repo, d), new com.maas.image.domain.vo.BlobUploadSession(r, repo, d, location, offset, null));
        }

        public void delete(String r, String repo, String d) {
            map.remove(key(r, repo, d));
        }

        public int deleteOlderThan(java.time.OffsetDateTime before) {
            return 0;
        }
    }

    /** 模拟 OCI 上传：HEAD 404 / POST 建会话 / PATCH 追加 / PUT 收尾。 */
    private static void handleTarget(HttpExchange ex, ByteArrayOutputStream assembled,
                                     AtomicReference<String> putDigest, AtomicLong patchCalls) throws IOException {
        String method = ex.getRequestMethod();
        String path = ex.getRequestURI().getPath();
        if ("HEAD".equals(method)) {
            ex.sendResponseHeaders(404, -1);
            ex.close();
            return;
        }
        if ("POST".equals(method)) {
            ex.getResponseHeaders().add("Location", "/v2/dst/repo/blobs/uploads/u1");
            ex.sendResponseHeaders(202, -1);
            ex.close();
            return;
        }
        if ("PATCH".equals(method)) {
            patchCalls.incrementAndGet();
            ex.getRequestBody().transferTo(assembled);
            ex.getResponseHeaders().add("Location", "/v2/dst/repo/blobs/uploads/u1");
            ex.sendResponseHeaders(202, -1);
            ex.close();
            return;
        }
        if ("PUT".equals(method)) {
            URI uri = ex.getRequestURI();
            String query = uri.getRawQuery();
            if (query != null && query.startsWith("digest=")) {
                putDigest.set(query.substring("digest=".length()));
            }
            ex.sendResponseHeaders(201, -1);
            ex.close();
            return;
        }
        byte[] body = "unsupported".getBytes(StandardCharsets.UTF_8);
        ex.sendResponseHeaders(405, body.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(body);
        }
    }
}
