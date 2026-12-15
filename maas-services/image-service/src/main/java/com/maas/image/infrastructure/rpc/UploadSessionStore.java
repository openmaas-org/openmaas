/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.infrastructure.rpc;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 分块上传续传会话存储。
 *
 * <p>键为 {@code sha256(registry|repository|digest)}，避免不同仓库/端点复用同一会话；
 * 文件写入持久目录 {@code maas.image.upload.session-dir}（挂载卷），跨容器重启保留。</p>
 */
@Component
public class UploadSessionStore {

    private static final Logger log = LoggerFactory.getLogger(UploadSessionStore.class);

    private final ObjectMapper mapper = new ObjectMapper();
    private final String dir;

    public UploadSessionStore(@Value("${maas.image.upload.session-dir:}") String dir) {
        this.dir = dir;
    }

    /** 上传会话（location + 已上传偏移）。 */
    public record Session(String registry, String repository, String digest, String location, long offset) {
    }

    /** 读取会话；不存在/损坏返回空。 */
    public Optional<Session> load(String registry, String repository, String digest) {
        Path f = file(registry, repository, digest);
        try {
            if (!Files.exists(f)) {
                return Optional.empty();
            }
            JsonNode n = mapper.readTree(Files.readAllBytes(f));
            String location = n.path("location").asText(null);
            if (location == null || location.isBlank()) {
                return Optional.empty();
            }
            return Optional.of(new Session(n.path("registry").asText(registry),
                    n.path("repository").asText(repository), n.path("digest").asText(digest),
                    location, n.path("offset").asLong(0)));
        } catch (Exception ex) {  // noqa: BLE001
            log.warn("[IMAGE UPLOAD] session load failed {}: {}", f, ex.getMessage());
            return Optional.empty();
        }
    }

    /** 保存会话（尽力而为）。 */
    public void save(String registry, String repository, String digest, String location, long offset) {
        Path f = file(registry, repository, digest);
        try {
            Files.createDirectories(f.getParent());
            ObjectNode node = mapper.createObjectNode();
            node.put("registry", registry);
            node.put("repository", repository);
            node.put("digest", digest);
            node.put("location", location);
            node.put("offset", offset);
            Files.write(f, mapper.writeValueAsBytes(node));
        } catch (Exception ex) {  // noqa: BLE001
            log.debug("[IMAGE UPLOAD] session save failed {}: {}", f, ex.getMessage());
        }
    }

    /** 清除会话。 */
    public void clear(String registry, String repository, String digest) {
        try {
            Files.deleteIfExists(file(registry, repository, digest));
        } catch (Exception ignored) {  // noqa: BLE001
            // 尽力而为
        }
    }

    /** 下载临时文件路径（断点续传），同会话目录。 */
    public Path partFile(String registry, String repository, String digest) {
        String base = (dir == null || dir.isBlank()) ? System.getProperty("java.io.tmpdir") : dir;
        return Path.of(base).resolve("maas-dl-" + hash(registry, repository, digest) + ".part");
    }

    /** 删除下载临时文件。 */
    public void clearPart(String registry, String repository, String digest) {
        try {
            Files.deleteIfExists(partFile(registry, repository, digest));
        } catch (Exception ignored) {  // noqa: BLE001
            // 尽力而为
        }
    }

    /** 会话文件路径：目录 + sha256(registry|repository|digest)。 */
    Path file(String registry, String repository, String digest) {
        String base = (dir == null || dir.isBlank()) ? System.getProperty("java.io.tmpdir") : dir;
        return Path.of(base).resolve("maas-upload-" + hash(registry, repository, digest) + ".json");
    }

    /** 会话键哈希（十六进制）。 */
    static String hash(String registry, String repository, String digest) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            String raw = (registry == null ? "" : registry) + "|"
                    + (repository == null ? "" : repository) + "|" + (digest == null ? "" : digest);
            return HexFormat.of().formatHex(md.digest(raw.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception ex) {  // noqa: BLE001
            return Integer.toHexString(raw(registry, repository, digest).hashCode());
        }
    }

    private static String raw(String registry, String repository, String digest) {
        return (registry == null ? "" : registry) + "|" + (repository == null ? "" : repository)
                + "|" + (digest == null ? "" : digest);
    }
}
