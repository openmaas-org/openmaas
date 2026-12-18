/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.image.app.port.RegistryTransfer;
import com.maas.image.app.support.ImageRegistryPublicUrl;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 镜像本地化：将上游镜像按层流式复制到本地 registry（默认失败即报错）。
 *
 * <p>支持镜像前缀重写、按源凭据，以及**平台集过滤**（多架构索引仅保留指定平台，
 * 并重建精简索引或直接指向单平台 manifest）。</p>
 */
@Service
public class ImageMirrorService {

    private static final Logger log = LoggerFactory.getLogger(ImageMirrorService.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String OCI_INDEX = "application/vnd.oci.image.index.v1+json";
    private static final String OCI_MANIFEST = "application/vnd.oci.image.manifest.v1+json";
    private static final String DOCKER_MANIFEST = "application/vnd.docker.distribution.manifest.v2+json";
    private static final String DOCKER_LIST = "application/vnd.docker.distribution.manifest.list.v2+json";

    /** Docker media type → OCI（本地 registry 仅接受 OCI）。 */
    static String normalizeMediaType(String mediaType) {
        if (mediaType == null || mediaType.isBlank() || DOCKER_MANIFEST.equals(mediaType)) {
            return OCI_MANIFEST;
        }
        if (DOCKER_LIST.equals(mediaType)) {
            return OCI_INDEX;
        }
        return mediaType;
    }

    private final RegistryTransfer transfer;
    private final Environment env;
    private final String localUrl;
    private final String localUser;
    private final String localPassword;
    private final String repositoryPrefix;
    private final String publicUrl;
    private final String publicHost;
    private final List<String> pullPlatforms;

    public ImageMirrorService(RegistryTransfer transfer, Environment env,
                              @Value("${maas.image.registry-url:}") String localUrl,
                              @Value("${maas.image.registry-user:}") String localUser,
                              @Value("${maas.image.registry-password:}") String localPassword,
                              @Value("${maas.image.mirror.repository-prefix:public/base}") String repositoryPrefix,
                              @Value("${maas.image.registry-public-url:}") String publicUrl,
                              @Value("${maas.image.pull.platforms:linux/amd64,linux/arm64/v8}") String platformsCsv) {
        this.transfer = transfer;
        this.env = env;
        this.localUrl = stripSlash(localUrl);
        this.localUser = localUser;
        this.localPassword = localPassword;
        this.repositoryPrefix = repositoryPrefix;
        this.publicUrl = publicUrl == null ? "" : publicUrl;
        this.publicHost = publicUrl != null && !publicUrl.isBlank() ? hostOf(publicUrl) : hostOf(this.localUrl);
        this.pullPlatforms = parsePlatforms(platformsCsv);
    }

    /**
     * 推导默认目标仓库（前缀 + 源仓库 basename）。
     *
     * @param sourceRef 上游引用
     * @return 本地目标仓库
     */
    public String defaultTargetRepository(String sourceRef) {
        return defaultTargetRepository(sourceRef, null);
    }

    /**
     * 推导默认目标仓库（前缀 + 分类 + 源仓库 basename）。
     *
     * @param sourceRef 上游引用
     * @param category  分类（os|hardware|framework|runtime|engine；空则推断）
     * @return 本地目标仓库
     */
    public String defaultTargetRepository(String sourceRef, String category) {
        SourceRef src = parse(sourceRef);
        String basename = src.repository().contains("/")
                ? src.repository().substring(src.repository().lastIndexOf('/') + 1) : src.repository();
        String cat = category == null || category.isBlank() ? inferCategory(basename) : category;
        if ("engine".equalsIgnoreCase(cat) || "inference".equalsIgnoreCase(cat)) {
            String prefix = repositoryPrefix.replaceFirst("/base$", "") + "/engine";
            return prefix + "/" + basename;
        }
        return repositoryPrefix + "/" + cat + "/" + basename;
    }

    /** 依据镜像名推断分类（os|hardware|framework|runtime）。 */
    static String inferCategory(String name) {
        String n = name == null ? "" : name.toLowerCase(java.util.Locale.ROOT);
        if (n.contains("rocm") || n.contains("cuda") || n.contains("nvidia") || n.contains("intel") || n.contains("amd")) {
            return "hardware";
        }
        if (n.contains("pytorch") || n.contains("torch") || n.contains("tensorflow") || n.contains("vllm")
                || n.contains("ollama") || n.contains("llama") || n.contains("jax") || n.contains("mxnet")) {
            return "framework";
        }
        if (n.contains("python") || n.contains("conda") || n.contains("openjdk") || n.contains("java")
                || n.contains("node") || n.contains("golang") || n.contains("dotnet")) {
            return "runtime";
        }
        return "os";
    }

    /**
     * 仅解析上游 digest（不复制，用于注册）。
     *
     * @param sourceRef 上游引用
     * @return digest
     */
    public String resolveDigest(String sourceRef) {
        SourceRef src = parse(sourceRef);
        RegistryTransfer.Endpoint source = sourceEndpoint(src.host());
        return transfer.resolveDigest(source, src.repository(), src.reference())
                .orElseThrow(() -> new BizException(ErrorCode.INVALID_PARAM,
                        "无法解析上游镜像 digest: " + sourceRef));
    }

    /** 未指定进度/目标仓库时本地化到默认路径。 */
    public MirrorResult mirror(String sourceRef, String targetTag) {
        return mirror(sourceRef, null, targetTag, null);
    }

    /** 本地化到指定仓库（无进度）。 */
    public MirrorResult mirror(String sourceRef, String targetRepository, String targetTag) {
        return mirror(sourceRef, targetRepository, targetTag, null, null);
    }

    /** 本地化（含进度，使用全局平台集）。 */
    public MirrorResult mirror(String sourceRef, String targetRepository, String targetTag, PullProgress progress) {
        return mirror(sourceRef, targetRepository, targetTag, progress, null);
    }

    /**
     * 本地化镜像，按平台集过滤多架构索引，支持字节级进度。
     */
    public MirrorResult mirror(String sourceRef, String targetRepository, String targetTag, PullProgress progress,
                               List<String> platformsOverride) {
        List<String> platforms = platformsOverride == null || platformsOverride.isEmpty()
                ? pullPlatforms : platformsOverride;
        if (localUrl.isBlank()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "未配置本地 registry（maas.image.registry-url）");
        }
        SourceRef src = parse(sourceRef);
        String targetRepo = targetRepository;
        if (targetRepo == null || targetRepo.isBlank()) {
            targetRepo = defaultTargetRepository(sourceRef, null);
        }
        RegistryTransfer.Endpoint source = sourceEndpoint(src.host());
        RegistryTransfer.Endpoint target = new RegistryTransfer.Endpoint(localUrl, localUser, localPassword);
        String tag = targetTag != null && !targetTag.isBlank() ? targetTag : src.reference();

        String digest = transfer.resolveDigest(source, src.repository(), src.reference())
                .orElseThrow(() -> new BizException(ErrorCode.INVALID_PARAM, "无法解析上游镜像 digest: " + sourceRef));
        try {
            RegistryTransfer.Manifest root = transfer.getManifest(source, src.repository(), digest)
                    .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "上游 manifest 不存在: " + sourceRef));
            CopyPlan plan = buildPlan(source, src.repository(), root, digest, platforms);
            if (progress != null) {
                progress.onTotal(plan.totalBytes());
                progress.onLog("INFO", "上游 " + sourceRef + " -> " + targetRepo + ":" + tag
                        + " 层数=" + plan.blobs().size() + " 总大小=" + plan.totalBytes() + " 字节");
            }
            copyBlobs(source, src.repository(), target, targetRepo, plan, progress);
            if (progress != null) {
                progress.onLog("INFO", "推送 manifest 到 " + targetRepo);
            }
            for (Leaf leaf : plan.leaves()) {
                transfer.putManifest(target, targetRepo, leaf.digest(), leaf.manifest().mediaType(), leaf.manifest().body());
            }
            String localDigest = publishRoot(target, targetRepo, tag, plan);
            Set<String> selectedPlatforms = new LinkedHashSet<>();
            for (Leaf leaf : plan.leaves()) {
                selectedPlatforms.add(leaf.platform());
            }
            String displayHost = ImageRegistryPublicUrl.resolve(publicUrl, publicHost);
            String localRef = displayHost + "/" + targetRepo + ":" + tag + "@" + localDigest;
            if (progress != null) {
                progress.onLog("INFO", "本地化完成 " + localRef + " platforms=" + selectedPlatforms);
            }
            log.info("[IMAGE MIRROR] {} -> {} ({}) platforms={}", sourceRef, localRef, localDigest, selectedPlatforms);
            return new MirrorResult(localDigest, localRef, targetRepo, tag, List.copyOf(selectedPlatforms));
        } catch (BizException ex) {
            throw ex;
        } catch (Exception ex) {  // noqa: BLE001
            throw new BizException(ErrorCode.INVALID_PARAM, "镜像本地化失败: " + ex.getMessage());
        }
    }

    /** 推送根 manifest（统一为 OCI：单平台 manifest / 多平台 index，覆盖既有 tag）并返回本地 digest。 */
    private String publishRoot(RegistryTransfer.Endpoint target, String dstRepo, String tag, CopyPlan plan) {
        if (plan.leaves().size() == 1) {
            Leaf leaf = plan.leaves().get(0);
            transfer.deleteManifest(target, dstRepo, tag);
            transfer.putManifest(target, dstRepo, leaf.digest(), OCI_MANIFEST, leaf.manifest().body());
            transfer.putManifest(target, dstRepo, tag, OCI_MANIFEST, leaf.manifest().body());
            return leaf.digest();
        }
        // 多平台：重建 OCI index（子项使用归一化后的 digest/mediaType）
        ObjectNode index = MAPPER.createObjectNode();
        index.put("schemaVersion", 2);
        index.put("mediaType", OCI_INDEX);
        ArrayNode manifests = index.putArray("manifests");
        for (Leaf leaf : plan.leaves()) {
            ObjectNode m = manifests.addObject();
            m.put("mediaType", OCI_MANIFEST);
            m.put("digest", leaf.digest());
            m.put("size", leaf.manifest().body().length);
            ObjectNode p = m.putObject("platform");
            Platform pf = Platform.parse(leaf.platform());
            p.put("os", pf.os());
            p.put("architecture", pf.architecture());
            if (pf.variant() != null) {
                p.put("variant", pf.variant());
            }
        }
        byte[] body = bytes(index);
        String newDigest = sha256(body);
        transfer.putManifest(target, dstRepo, newDigest, OCI_INDEX, body);
        transfer.deleteManifest(target, dstRepo, tag);
        transfer.putManifest(target, dstRepo, tag, OCI_INDEX, body);
        return newDigest;
    }

    /** 归一化叶子 manifest 为 OCI manifest（重写 mediaType 并重算 digest）。 */
    private Leaf normalizeLeaf(RegistryTransfer.Manifest m, String digest, String platform, JsonNode node) {
        if (m == null || m.body() == null) {
            return new Leaf(m, digest, platform, node);
        }
        JsonNode json = parse(m.body());
        if (json.isObject() && !json.has("manifests")) {
            ObjectNode obj = (ObjectNode) json;
            obj.put("mediaType", OCI_MANIFEST);
            byte[] body = bytes(obj);
            String newDigest = sha256(body);
            return new Leaf(new RegistryTransfer.Manifest(OCI_MANIFEST, newDigest, body), newDigest, platform, node);
        }
        return new Leaf(new RegistryTransfer.Manifest(OCI_MANIFEST, digest, m.body()), digest, platform, node);
    }

    /** 构建复制计划：应用平台过滤。 */
    private CopyPlan buildPlan(RegistryTransfer.Endpoint source, String srcRepo,
                               RegistryTransfer.Manifest root, String rootDigest, List<String> platforms) {
        JsonNode rootJson = parse(root.body());
        List<Leaf> leaves = new ArrayList<>();
        boolean filtered;
        if (rootJson.has("manifests")) {
            List<Leaf> all = new ArrayList<>();
            for (JsonNode child : rootJson.path("manifests")) {
                String childDigest = child.path("digest").asText(null);
                if (childDigest == null) {
                    continue;
                }
                Platform pf = Platform.fromNode(child.path("platform"));
                if (pf.os() == null || pf.architecture() == null) {
                    continue;
                }
                if ("unknown".equals(pf.os()) || "unknown".equals(pf.architecture())) {
                    continue; // 跳过 attestation
                }
                all.add(new Leaf(null, childDigest, pf.toString(), child));
            }
            if (platforms.isEmpty()) {
                leaves.addAll(all);
                filtered = false;
            } else {
                for (Leaf leaf : all) {
                    if (matches(leaf.platform(), platforms)) {
                        leaves.add(leaf);
                    }
                }
                if (leaves.isEmpty()) {
                    throw new BizException(ErrorCode.INVALID_PARAM, "平台集无匹配: " + platforms);
                }
                filtered = leaves.size() != all.size();
            }
            for (int i = 0; i < leaves.size(); i++) {
                Leaf l = leaves.get(i);
                RegistryTransfer.Manifest m = transfer.getManifest(source, srcRepo, l.digest())
                        .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "子 manifest 不存在: " + l.digest()));
                leaves.set(i, normalizeLeaf(m, l.digest(), l.platform(), l.node()));
            }
        } else {
            String platform = singlePlatform(source, srcRepo, rootJson);
            leaves.add(normalizeLeaf(root, rootDigest, platform, null));
            if (!platforms.isEmpty() && !matches(platform, platforms)) {
                throw new BizException(ErrorCode.INVALID_PARAM, "平台不匹配: " + platform + " not in " + platforms);
            }
            filtered = false;
        }
        List<BlobRef> blobs = new ArrayList<>();
        long total = 0;
        for (Leaf leaf : leaves) {
            JsonNode json = parse(leaf.manifest().body());
            JsonNode config = json.path("config");
            if (config.hasNonNull("digest")) {
                long size = config.path("size").asLong(0);
                blobs.add(new BlobRef(config.path("digest").asText(), size));
                total += size;
            }
            for (JsonNode layer : json.path("layers")) {
                long size = layer.path("size").asLong(0);
                blobs.add(new BlobRef(layer.path("digest").asText(), size));
                total += size;
            }
        }
        return new CopyPlan(leaves, blobs, total, rootDigest, root.mediaType(), root.body(),
                filtered && leaves.size() > 1);
    }

    /** 单平台 manifest 的 platform（读 config blob 的 os/architecture/variant）。 */
    private String singlePlatform(RegistryTransfer.Endpoint source, String srcRepo, JsonNode manifestJson) {
        JsonNode configRef = manifestJson.path("config");
        if (configRef.hasNonNull("digest")) {
            byte[] cfg = transfer.getBlob(source, srcRepo, configRef.path("digest").asText()).orElse(null);
            if (cfg != null) {
                return Platform.fromConfig(parse(cfg)).toString();
            }
        }
        return "linux/amd64";
    }

    private boolean matches(String platform, List<String> platforms) {
        return platformMatches(platform, platforms);
    }

    /**
     * 平台过滤匹配（os/arch 一致且变体兼容）。
     *
     * <p>变体兼容：请求未指定变体视为通配；空变体按架构默认归一（arm64→v8、arm→v7），
     * 因此 `linux/arm64` 与 `linux/arm64/v8` 视为同一平台。</p>
     *
     * @param platform  可用平台
     * @param platforms 期望平台列表（空=不过滤）
     * @return 是否匹配
     */
    static boolean platformMatches(String platform, List<String> platforms) {
        if (platforms == null || platforms.isEmpty()) {
            return true;
        }
        Platform p = Platform.parse(platform);
        for (String want : platforms) {
            Platform w = Platform.parse(want);
            if (!w.os().equals(p.os()) || !w.architecture().equals(p.architecture())) {
                continue;
            }
            if (Platform.variantMatches(w.architecture(), w.variant(), p.variant())) {
                return true;
            }
        }
        return false;
    }

    private void copyBlobs(RegistryTransfer.Endpoint source, String srcRepo,
                           RegistryTransfer.Endpoint target, String dstRepo, CopyPlan plan, PullProgress progress) {
        long[] copied = {0};
        for (BlobRef blob : plan.blobs()) {
            final long base = copied[0];
            String shortDigest = blob.digest().length() > 19 ? blob.digest().substring(0, 19) : blob.digest();
            if (progress != null) {
                progress.onLog("INFO", "复制层 " + shortDigest + " size=" + blob.size() + " 字节");
            }
            transfer.copyBlob(source, srcRepo, blob.digest(), target, dstRepo,
                    (d, b) -> { if (progress != null) progress.onProgress(base + b); });
            copied[0] = base + blob.size();
            if (progress != null) {
                progress.onLog("INFO", "完成层 " + shortDigest);
            }
        }
        if (progress != null) {
            progress.onProgress(copied[0]);
        }
    }

    private RegistryTransfer.Endpoint sourceEndpoint(String host) {
        // 私有/回环仓库默认 http（本地 zot 等），其余 https
        boolean privateHost = host.startsWith("localhost") || host.startsWith("127.0.0.1")
                || host.startsWith("192.168.") || host.startsWith("10.") || host.startsWith("172.");
        String defaultUrl = "docker.io".equals(host) ? "https://registry-1.docker.io"
                : (privateHost ? "http://" : "https://") + host;
        String baseUrl = env.getProperty("maas.image.sources." + host, defaultUrl);
        String user = env.getProperty("maas.image.sources." + host + ".username", "");
        String password = env.getProperty("maas.image.sources." + host + ".password", "");
        if (!baseUrl.contains("://")) {
            baseUrl = "https://" + baseUrl;
        }
        return new RegistryTransfer.Endpoint(stripSlash(baseUrl), user, password);
    }

    private SourceRef parse(String sourceRef) {
        String ref = sourceRef == null ? "" : sourceRef.trim();
        if (ref.startsWith("http://") || ref.startsWith("https://")) {
            ref = ref.substring(ref.indexOf("://") + 3);
        }
        int at = ref.indexOf('@');
        String refPart = at >= 0 ? ref.substring(0, at) : ref;
        String digestRef = at >= 0 ? ref.substring(at + 1) : null;
        String host;
        String rest;
        int slash = refPart.indexOf('/');
        String first = slash >= 0 ? refPart.substring(0, slash) : "";
        if (first.contains(".") || first.contains(":") || "localhost".equals(first)) {
            host = first;
            rest = refPart.substring(slash + 1);
        } else {
            host = "docker.io";
            rest = refPart;
        }
        String reference;
        String repository;
        if (digestRef != null) {
            repository = rest;
            reference = digestRef;
        } else {
            int colon = rest.lastIndexOf(':');
            if (colon > rest.lastIndexOf('/')) {
                repository = rest.substring(0, colon);
                reference = rest.substring(colon + 1);
            } else {
                repository = rest;
                reference = "latest";
            }
        }
        if (repository.isBlank()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "非法镜像引用: " + sourceRef);
        }
        return new SourceRef(host, repository, reference);
    }

    private JsonNode parse(byte[] body) {
        try {
            return MAPPER.readTree(body);
        } catch (Exception ex) {  // noqa: BLE001
            throw new BizException(ErrorCode.INVALID_PARAM, "镜像 JSON 解析失败: " + ex.getMessage());
        }
    }

    private byte[] bytes(JsonNode node) {
        try {
            return MAPPER.writeValueAsBytes(node);
        } catch (Exception ex) {  // noqa: BLE001
            throw new BizException(ErrorCode.INVALID_PARAM, "索引序列化失败: " + ex.getMessage());
        }
    }

    private String sha256(byte[] body) {
        try {
            return "sha256:" + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(body));
        } catch (Exception ex) {  // noqa: BLE001
            throw new BizException(ErrorCode.INVALID_PARAM, "digest 计算失败: " + ex.getMessage());
        }
    }

    private static List<String> parsePlatforms(String csv) {
        List<String> list = new ArrayList<>();
        if (csv == null || csv.isBlank()) {
            // 未配置：按宿主架构
            String arch = System.getProperty("os.arch", "amd64");
            if (arch.contains("aarch64") || arch.contains("arm64")) {
                list.add("linux/arm64/v8");
            } else if (arch.contains("x86") || arch.contains("amd64")) {
                list.add("linux/amd64");
            }
            return list;
        }
        for (String p : csv.split(",")) {
            if (!p.isBlank()) {
                list.add(p.trim());
            }
        }
        return list;
    }

    private static String stripSlash(String url) {
        return url == null ? "" : url.replaceAll("/$", "");
    }

    private static String hostOf(String url) {
        String u = stripSlash(url);
        return u.contains("://") ? u.substring(u.indexOf("://") + 3) : u;
    }

    /** 平台（os/arch[/variant]）。 */
    private record Platform(String os, String architecture, String variant) {
        static Platform parse(String s) {
            String[] parts = s.split("/");
            String os = parts.length > 0 ? parts[0] : "linux";
            String arch = parts.length > 1 ? parts[1] : "amd64";
            String variant = parts.length > 2 && !parts[2].isBlank() ? parts[2] : null;
            return new Platform(os, arch, variant);
        }

        static Platform fromNode(JsonNode node) {
            String os = node.path("os").asText(null);
            String arch = node.path("architecture").asText(null);
            String variant = node.hasNonNull("variant") ? node.path("variant").asText() : null;
            return new Platform(os, arch, variant);
        }

        static Platform fromConfig(JsonNode config) {
            String os = config.path("os").asText("linux");
            String arch = config.path("architecture").asText("amd64");
            String variant = config.hasNonNull("variant") ? config.path("variant").asText() : null;
            return new Platform(os, arch, variant);
        }

        @Override
        public String toString() {
            return variant == null ? os + "/" + architecture : os + "/" + architecture + "/" + variant;
        }

        /** 变体兼容：请求空变体视为通配；空变体按架构默认归一（arm64→v8、arm→v7）。 */
        static boolean variantMatches(String arch, String want, String have) {
            String w = canonicalVariant(arch, want);
            String h = canonicalVariant(arch, have);
            return w.isEmpty() || h.isEmpty() || w.equals(h);
        }

        private static String canonicalVariant(String arch, String variant) {
            if (variant == null || variant.isBlank()) {
                if ("arm64".equals(arch)) {
                    return "v8";
                }
                if ("arm".equals(arch)) {
                    return "v7";
                }
                return "";
            }
            return variant;
        }
    }

    private record SourceRef(String host, String repository, String reference) {
    }

    private record Leaf(RegistryTransfer.Manifest manifest, String digest, String platform, JsonNode node) {
    }

    private record BlobRef(String digest, long size) {
    }

    private record CopyPlan(List<Leaf> leaves, List<BlobRef> blobs, long totalBytes, String rootDigest,
                            String rootMediaType, byte[] rootBody, boolean filtered) {
    }

    /** 拉取进度回调。 */
    public interface PullProgress {
        void onTotal(long totalBytes);

        void onProgress(long doneBytes);

        /** 过程日志（默认忽略，供详情页展示）。 */
        default void onLog(String level, String message) {
        }
    }

    /**
     * 本地化结果。
     *
     * @param digest           本地镜像 digest（可能为过滤后重建索引的 digest）
     * @param localRef         本地仓库全路径
     * @param targetRepository 目标仓库
     * @param targetTag        目标 tag
     * @param platforms        本地包含的平台
     */
    public record MirrorResult(String digest, String localRef, String targetRepository, String targetTag,
                               List<String> platforms) {
    }

    /**
     * 同仓库别名（tag 回滚）：将既有 digest 的 manifest 复制为新 tag（标签不可覆盖，故仅新增别名）。
     *
     * @param repository 仓库（本地规范化，无 host/tag）
     * @param digest     目标摘要
     * @param aliasTag   新 tag
     * @return 别名解析后的摘要
     */
    public String aliasTag(String repository, String digest, String aliasTag) {
        if (localUrl.isBlank()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "未配置本地 registry（maas.image.registry-url）");
        }
        if (repository == null || repository.isBlank() || digest == null || digest.isBlank()
                || aliasTag == null || aliasTag.isBlank()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "回滚参数不完整（repository/digest/tag）");
        }
        RegistryTransfer.Endpoint target = new RegistryTransfer.Endpoint(localUrl, localUser, localPassword);
        RegistryTransfer.Manifest manifest = transfer.getManifest(target, repository, digest)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "manifest 不存在: " + repository + "@" + digest));
        transfer.putManifest(target, repository, aliasTag, manifest.mediaType(), manifest.body());
        log.info("[IMAGE ROLLBACK] alias {}:{} -> {}", repository, aliasTag, digest);
        return transfer.resolveDigest(target, repository, aliasTag).orElse(digest);
    }
}
