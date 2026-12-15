/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.app.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.maas.training.app.port.TrainerCatalog;
import com.maas.training.infrastructure.rpc.HttpImageCatalogClient;
import com.maas.training.infrastructure.rpc.RegistryProbe;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 训练运行时镜像候选服务（交付物⑧ R1：静态优先 + 动态兜底）。
 *
 * <p>分层：app。静态来自 trainers.yaml {@code runtime_images}；动态来自镜像服务产物（失败即空）。</p>
 */
@Service
public class RuntimeImageService {

    private final TrainerCatalog catalog;
    private final HttpImageCatalogClient imageClient;
    private final RegistryProbe registryProbe;
    private final String defaultBackend;
    private final String packagesUrl;
    private final String archFallback;
    private final com.fasterxml.jackson.databind.ObjectMapper objectMapper;

    public RuntimeImageService(TrainerCatalog catalog,
                              HttpImageCatalogClient imageClient,
                              RegistryProbe registryProbe,
                              @Value("${maas.training.trainer-backend:amd}") String defaultBackend,
                              @Value("${maas.training.packages-url:http://minio.example.com:19000/maas-packages}") String packagesUrl,
                              @Value("${maas.training.image.arch-fallback:off}") String archFallback,
                              com.fasterxml.jackson.databind.ObjectMapper objectMapper) {
        this.catalog = catalog;
        this.imageClient = imageClient;
        this.registryProbe = registryProbe;
        this.defaultBackend = defaultBackend;
        this.packagesUrl = packagesUrl == null ? "" : packagesUrl.replaceAll("/+$", "");
        this.archFallback = archFallback == null ? "off" : archFallback.trim().toLowerCase(Locale.ROOT);
        this.objectMapper = objectMapper;
    }

    /** 厂商 → 统一模板基础镜像（仅 cpu/amd 已入库纳入统一模板）。 */
    private static String templateBaseImage(String vendor) {
        return switch (vendor) {
            case "cpu" -> "public/base/runtime/python:3.12-slim";
            case "amd" -> "public/base/training/rocm-pytorch:latest";
            default -> null;
        };
    }

    /** 运行时镜像 tag（`<vendor>-<version>[-<content>]`）。 */
    public String imageTag(String vendor, String content, String repository, String version) {
        JsonNode node = catalog.runtimeImages();
        String repo = repository == null || repository.isBlank()
                ? node.path("repository").asText("maas/model-trainer") : repository;
        String v = vendor == null || vendor.isBlank() ? "cpu" : vendor.trim().toLowerCase(Locale.ROOT);
        String cv = content == null || content.isBlank() ? "standard" : content.trim().toLowerCase(Locale.ROOT);
        String ver = version == null || version.isBlank()
                ? node.path("versions").path(v).asText("dev") : version;
        return repo + ":" + v + "-" + ver + ("standard".equals(cv) ? "" : "-" + cv);
    }

    /** 构建产物镜像名（构建成功后供向导选中）。 */
    public String builtImage(String vendor, String content, String repository, String version) {
        return imageTag(vendor, content, repository, version);
    }

    /**
     * 生成统一模板 ImageSpec（对齐 {@code deploy/images/spec-templates/50/55}，cpu/amd）。
     *
     * @param vendor     厂商（cpu/amd）
     * @param content    内容策略（standard/full）
     * @param repository 产物仓库（默认取 runtime_images.repository）
     * @param version    版本（默认取 runtime_images.versions.<vendor>）
     * @return ImageSpec JSON
     */
    public String buildSpec(String vendor, String content, String repository, String version) {
        return buildSpec(vendor, content, repository, version, "amd64");
    }

    /**
     * 生成统一模板 ImageSpec（可指定目标架构）。
     *
     * @param arch 目标架构（amd64/arm64，默认 amd64）
     */
    public String buildSpec(String vendor, String content, String repository, String version, String arch) {
        String v = vendor == null || vendor.isBlank() ? "cpu" : vendor.trim().toLowerCase(Locale.ROOT);
        String cv = content == null || content.isBlank() ? "standard" : content.trim().toLowerCase(Locale.ROOT);
        String base = templateBaseImage(v);
        if (base == null) {
            throw new com.maas.common.core.exception.BizException(
                    com.maas.common.core.error.ErrorCode.INVALID_PARAM,
                    "该厂商暂无统一模板（仅支持 cpu/amd）: " + v);
        }
        JsonNode node = catalog.runtimeImages();
        String repo = repository == null || repository.isBlank()
                ? node.path("repository").asText("maas/model-trainer") : repository;
        String ver = version == null || version.isBlank()
                ? node.path("versions").path(v).asText("dev") : version;
        try {
            var root = objectMapper.createObjectNode();
            root.put("apiVersion", "image.maas.io/v1");
            root.put("kind", "ImageSpec");
            root.set("metadata", metadataNode(v, ver, cv));
            String a = arch == null || arch.isBlank() ? "amd64" : arch.trim().toLowerCase(Locale.ROOT);
            root.set("spec", specNode(v, cv, base, repo, ver, a));
            return objectMapper.writeValueAsString(root);
        } catch (Exception ex) {  // noqa: BLE001
            throw new com.maas.common.core.exception.BizException(
                    com.maas.common.core.error.ErrorCode.INVALID_PARAM, "生成镜像规格失败: " + ex.getMessage());
        }
    }

    private com.fasterxml.jackson.databind.node.ObjectNode metadataNode(String v, String ver, String cv) {
        var metadata = objectMapper.createObjectNode();
        String nameVer = ver.replace('.', '-').replaceAll("[^a-z0-9-]", "");
        metadata.put("name", "model-trainer-" + v + "-" + nameVer + ("standard".equals(cv) ? "" : "-" + cv));
        metadata.put("description", v.toUpperCase(Locale.ROOT) + " 训练运行时（统一模板）");
        var labels = objectMapper.createObjectNode();
        labels.put("org.opencontainers.image.title", "model-trainer-" + v);
        labels.put("org.opencontainers.image.version", ver);
        labels.put("maas.role", "train");
        labels.put("maas.vendor", v);
        labels.put("maas.python", "3.12");
        metadata.set("labels", labels);
        return metadata;
    }

    private com.fasterxml.jackson.databind.node.ObjectNode specNode(String v, String cv, String base,
                                                                    String repo, String ver, String arch) {
        var spec = objectMapper.createObjectNode();
        spec.put("baseImage", base);
        var platforms = objectMapper.createArrayNode();
        platforms.add("linux/" + arch);
        spec.set("platforms", platforms);
        spec.put("vendor", v);
        spec.put("accelerator", "cpu".equals(v) ? "none" : "rocm");
        spec.set("build", buildNode(v, cv));
        var postBuild = objectMapper.createArrayNode();
        postBuild.add(objectMapper.createObjectNode().put("shell", "pip cache purge"));
        spec.set("postBuild", postBuild);
        spec.set("healthcheck", healthcheckNode());
        var output = objectMapper.createObjectNode();
        output.put("repository", repo);
        output.put("tag", v + "-" + ver + ("standard".equals(cv) ? "" : "-" + cv));
        spec.set("output", output);
        spec.put("license", "Apache-2.0");
        spec.put("source", "self-built");
        return spec;
    }

    private com.fasterxml.jackson.databind.node.ObjectNode buildNode(String v, String cv) {
        var build = objectMapper.createObjectNode();
        build.put("mode", "structured");
        var sysPkgs = objectMapper.createArrayNode();
        for (String p : List.of("curl", "ca-certificates", "tzdata", "procps")) {
            sysPkgs.add(p);
        }
        build.set("systemPackages", sysPkgs);
        var python = objectMapper.createObjectNode();
        python.put("version", "3.12");
        python.put("packageManager", "pip");
        build.set("python", python);
        build.set("frameworks", frameworksNode(v, cv));
        build.set("pip", pipNode());
        var entry = objectMapper.createArrayNode();
        entry.add("python");
        entry.add("-m");
        entry.add("model_trainer.main");
        build.set("entrypoint", entry);
        var env = objectMapper.createObjectNode();
        env.put("PYTHONUNBUFFERED", "1");
        build.set("env", env);
        var files = objectMapper.createArrayNode();
        files.add(fileNode("/etc/maas/image-info.json", imageInfoJson(v)));
        files.add(fileNode("/etc/maas/build-history.json", buildHistoryJson(v)));
        build.set("files", files);
        return build;
    }

    /** 统一框架集（与模板一致：真实版本；cpu 指定 torch CPU 索引）。 */
    private com.fasterxml.jackson.databind.node.ArrayNode frameworksNode(String v, String cv) {
        var arr = objectMapper.createArrayNode();
        if ("cpu".equals(v)) {
            arr.add(frameworkNode("torch", "2.4.0", "https://download.pytorch.org/whl/cpu"));
        }
        arr.add(frameworkNode("transformers", "4.46.3", null));
        arr.add(frameworkNode("datasets", "3.2.0", null));
        arr.add(frameworkNode("accelerate", "1.0.1", null));
        arr.add(frameworkNode("peft", "0.14.0", null));
        arr.add(frameworkNode("safetensors", "0.4.5", null));
        if ("full".equals(cv)) {
            for (String f : List.of("deepspeed", "bitsandbytes", "unsloth", "onnx")) {
                arr.add(frameworkNode(f, null, null));
            }
        }
        return arr;
    }

    /** 内网 wheel（运行时 SDK + 训练运行时）安装项。 */
    private com.fasterxml.jackson.databind.node.ArrayNode pipNode() {
        var arr = objectMapper.createArrayNode();
        arr.add(pipEntry(packagesUrl + "/maas_runtime_sdk-0.1.0-py3-none-any.whl"));
        arr.add(pipEntry(packagesUrl + "/maas_model_trainer-0.1.1-py3-none-any.whl"));
        return arr;
    }

    private com.fasterxml.jackson.databind.node.ObjectNode pipEntry(String name) {
        var n = objectMapper.createObjectNode();
        n.put("name", name);
        return n;
    }

    private com.fasterxml.jackson.databind.node.ObjectNode frameworkNode(String name, String version, String source) {
        var n = objectMapper.createObjectNode();
        n.put("name", name);
        if (version != null) {
            n.put("version", version);
        }
        if (source != null) {
            n.put("source", source);
        }
        return n;
    }

    private com.fasterxml.jackson.databind.node.ObjectNode fileNode(String dest, String content) {
        var n = objectMapper.createObjectNode();
        n.put("dest", dest);
        n.put("content", content);
        return n;
    }

    private com.fasterxml.jackson.databind.node.ObjectNode healthcheckNode() {
        var hc = objectMapper.createObjectNode();
        var test = objectMapper.createArrayNode();
        test.add("CMD-SHELL");
        test.add("python -c \"import urllib.request,sys; sys.exit(0 if urllib.request.urlopen('http://127.0.0.1:8001/healthz/live',timeout=2).status==200 else 1)\"");
        hc.set("test", test);
        hc.put("interval", "30s");
        hc.put("retries", 3);
        return hc;
    }

    private String imageInfoJson(String v) {
        var info = objectMapper.createObjectNode();
        info.put("schema", "maas.image.info/v1");
        info.put("role", "train");
        info.put("vendor", v);
        info.put("accelerator", "cpu".equals(v) ? "none" : "rocm");
        info.put("python", "3.12");
        var caps = objectMapper.createArrayNode();
        for (String c : List.of("lora", "qlora", "full", "dpo", "pretrain")) {
            caps.add(c);
        }
        info.set("capabilities", caps);
        var libs = objectMapper.createArrayNode();
        libs.add(libNode("torch", "cpu".equals(v) ? "2.4.0+cpu" : "2.10.0+rocm7.2.2"));
        libs.add(libNode("transformers", "4.46.3"));
        libs.add(libNode("datasets", "3.2.0"));
        libs.add(libNode("accelerate", "1.0.1"));
        libs.add(libNode("peft", "0.14.0"));
        libs.add(libNode("safetensors", "0.4.5"));
        info.set("libraries", libs);
        var entry = objectMapper.createArrayNode();
        entry.add("python");
        entry.add("-m");
        entry.add("model_trainer.main");
        info.set("entrypoint", entry);
        info.put("notes", "数据/权重不入镜像；凭证运行期注入；registry 前缀由平台补齐");
        return info.toString();
    }

    private com.fasterxml.jackson.databind.node.ObjectNode libNode(String name, String version) {
        var n = objectMapper.createObjectNode();
        n.put("name", name);
        n.put("version", version);
        return n;
    }

    private String buildHistoryJson(String v) {
        var hist = objectMapper.createObjectNode();
        hist.put("schema", "maas.image.build-history/v1");
        hist.put("vendor", v);
        var stages = objectMapper.createArrayNode();
        stages.add(stageNode("base", "OS + Python 3.12"));
        stages.add(stageNode("runtime", "训练依赖（统一模板）"));
        stages.add(stageNode("task", "entrypoint/model_trainer.main + image-info/build-history"));
        hist.set("stages", stages);
        return hist.toString();
    }

    private com.fasterxml.jackson.databind.node.ObjectNode stageNode(String stage, String desc) {
        var n = objectMapper.createObjectNode();
        n.put("stage", stage);
        n.put("desc", desc);
        return n;
    }

    /** 触发镜像构建，返回构建任务 ID。 */
    public String triggerBuild(String specJson, String nodeId) {
        return imageClient.createBuild(specJson, nodeId, "training");
    }

    /** 构建任务详情（透传镜像服务）。 */
    public JsonNode buildDetail(String buildId) {
        return imageClient.buildDetail(buildId);
    }

    /** 构建任务增量事件（透传）。 */
    public JsonNode buildEvents(String buildId, long after, int limit) {
        return imageClient.buildEvents(buildId, after, limit);
    }

    /** 是否允许 arm64 回退 amd64（qemu 用户态模拟；默认 off）。 */
    private boolean fallbackEnabled() {
        return "arm64-amd64".equals(archFallback) || "on".equals(archFallback) || "true".equals(archFallback);
    }

    /** 是否允许 arm64 回退 amd64 镜像（默认关；需宿主 qemu/binfmt）。 */
    public boolean archFallbackAllowed(String arch, String image) {
        return isArm64(arch) && fallbackEnabled()
                && Boolean.TRUE.equals(registryProbe.archCheck(image, "amd64"));
    }

    /** 架构校验（三态透传）。 */
    public Boolean archCheck(String image, String arch) {
        return registryProbe.archCheck(image, arch);
    }

    /** 运行时镜像视图。 */
    public RuntimeImagesView list(String platform) {
        return list(platform, null);
    }

    /** 运行时镜像视图（含目标架构可用性）。 */
    public RuntimeImagesView list(String platform, String arch) {
        JsonNode node = catalog.runtimeImages();
        String repository = node.path("repository").asText("maas/model-trainer");
        JsonNode versions = node.path("versions");
        List<String> contentVariants = new ArrayList<>();
        node.path("content_variants").forEach(v -> contentVariants.add(v.asText()));
        if (contentVariants.isEmpty()) {
            contentVariants.add("standard");
        }
        List<Candidate> statics = new ArrayList<>();
        List<String> vendors = new ArrayList<>();
        if (versions.isObject()) {
            var it = versions.fields();
            while (it.hasNext()) {
                var e = it.next();
                String vendor = e.getKey();
                String version = e.getValue().asText();
                vendors.add(vendor);
                String stdImage = repository + ":" + vendor + "-" + version;
                statics.add(new Candidate(stdImage, vendor, "standard", "static",
                        arch == null || arch.isBlank() ? registryProbe.available(stdImage)
                                : registryProbe.availableForArch(stdImage, arch), false));
                for (String cv : contentVariants) {
                    if (!"standard".equals(cv)) {
                        String img = repository + ":" + vendor + "-" + version + "-" + cv;
                        statics.add(new Candidate(img, vendor, cv, "static",
                                arch == null || arch.isBlank() ? registryProbe.available(img)
                                        : registryProbe.availableForArch(img, arch), false));
                    }
                }
            }
        }
        List<String> dynamic = imageClient.listArtifacts(repository);
        Candidate resolved = resolve(platform, statics, dynamic, arch);
        return new RuntimeImagesView(repository, vendors, contentVariants, statics, dynamic, resolved);
    }

    /**
     * 按厂商解析可用运行时镜像候选（静态 runtime_images 优先，动态产物兜底）。
     *
     * <p>可达时返回 available=true 的候选；不可达时返回静态候选（available=false，供回退判定与提示）。</p>
     *
     * @param vendor  厂商（nvidia/amd/huawei/intel/cpu）
     * @param content 内容策略（standard/full）
     * @return 候选（无该厂商声明时为空）
     */
    public Candidate resolveForVendor(String vendor, String content) {
        return resolveForVendor(vendor, content, null);
    }

    /** 按厂商+架构解析可用运行时镜像（arch 为空则只校验存在性）。 */
    public Candidate resolveForVendor(String vendor, String content, String arch) {
        JsonNode node = catalog.runtimeImages();
        String repository = node.path("repository").asText("maas/model-trainer");
        String v = vendor == null ? "" : vendor.trim().toLowerCase(Locale.ROOT);
        String cv = content == null || content.isBlank() ? "standard" : content.trim().toLowerCase(Locale.ROOT);
        String version = node.path("versions").path(v).asText("");
        if (!version.isBlank()) {
            String img = repository + ":" + v + "-" + version + ("standard".equals(cv) ? "" : "-" + cv);
            boolean ok = arch == null || arch.isBlank() ? registryProbe.available(img)
                    : registryProbe.availableForArch(img, arch);
            if ("standard".equals(cv) && ok) {
                return new Candidate(img, v, cv, "static", true, false);
            }
            // 回退：arm64 节点允许回退 amd64 镜像（qemu 用户态模拟；默认关）
            if ("standard".equals(cv) && !ok && isArm64(arch) && fallbackEnabled()
                    && registryProbe.availableForArch(img, "amd64")) {
                return new Candidate(img, v, cv, "static", true, true);
            }
        }
        String prefix = repository + ":" + v;
        for (String img : imageClient.listArtifacts(repository)) {
            if (img.startsWith(prefix) && registryAvailable(img, arch)) {
                return new Candidate(img, v, "standard", "dynamic", true, false);
            }
            if (img.startsWith(prefix) && isArm64(arch) && fallbackEnabled()
                    && registryProbe.availableForArch(img, "amd64")) {
                return new Candidate(img, v, "standard", "dynamic", true, true);
            }
        }
        if (!version.isBlank()) {
            String img = repository + ":" + v + "-" + version + ("standard".equals(cv) ? "" : "-" + cv);
            return new Candidate(img, v, cv, "static", false, false);
        }
        return null;
    }

    /** 是否 arm64（含 arm64/v8 等变体）。 */
    private static boolean isArm64(String arch) {
        return arch != null && arch.trim().toLowerCase(Locale.ROOT).startsWith("arm64");
    }

    private boolean registryAvailable(String img, String arch) {
        return arch == null || arch.isBlank() ? registryProbe.available(img) : registryProbe.availableForArch(img, arch);
    }

    private Candidate resolve(String platform, List<Candidate> statics, List<String> dynamic, String arch) {
        String vendor = toVendor(platform);
        for (Candidate c : statics) {
            if (c.vendor().equals(vendor) && "standard".equals(c.content()) && c.available()) {
                return c;
            }
        }
        String prefix = "maas/model-trainer:" + vendor;
        for (String img : dynamic) {
            if (img.startsWith(prefix) && registryAvailable(img, arch)) {
                return new Candidate(img, vendor, "standard", "dynamic", true, false);
            }
            if (img.startsWith(prefix) && isArm64(arch) && fallbackEnabled()
                    && registryProbe.availableForArch(img, "amd64")) {
                return new Candidate(img, vendor, "standard", "dynamic", true, true);
            }
        }
        // 回退：仍返回该厂商静态候选（标记不可达），便于前端提示与构建
        for (Candidate c : statics) {
            if (c.vendor().equals(vendor) && "standard".equals(c.content())) {
                return c;
            }
        }
        return null;
    }

    /** 计算平台 → 厂商（cuda→nvidia / rocm→amd / cann→huawei / xpu→intel / cpu→cpu / auto→默认后端）。 */
    public String toVendor(String platform) {
        String p = platform == null ? "" : platform.trim().toLowerCase(Locale.ROOT);
        return switch (p) {
            case "cuda" -> "nvidia";
            case "rocm" -> "amd";
            case "cann" -> "huawei";
            case "xpu" -> "intel";
            case "cpu" -> "cpu";
            default -> {
                String b = defaultBackend == null ? "" : defaultBackend.trim().toLowerCase(Locale.ROOT);
                yield b.isBlank() ? "cpu" : ("rocm".equals(b) ? "amd" : b);
            }
        };
    }

    /**
     * 运行时镜像候选。
     *
     * @param image   完整镜像引用
     * @param vendor  厂商
     * @param content 内容策略（standard/full）
     * @param source  来源（static/dynamic）
     * @param available registry 是否可达/已存在
     */
    public record Candidate(String image, String vendor, String content, String source, boolean available,
                            boolean emulated) {
    }

    /**
     * 运行时镜像视图。
     *
     * @param repository     仓库
     * @param vendors        厂商集合
     * @param contentVariants 内容策略
     * @param statics        静态候选
     * @param dynamic        动态候选（镜像引用）
     * @param resolved       按平台解析的默认候选（可空）
     */
    public record RuntimeImagesView(String repository, List<String> vendors, List<String> contentVariants,
                                    List<Candidate> statics, List<String> dynamic, Candidate resolved) {
    }
}
