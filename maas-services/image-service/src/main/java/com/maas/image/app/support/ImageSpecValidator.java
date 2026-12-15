/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * ImageSpec 格式+语义校验（P0 §4；不引入外部 JSON Schema 依赖，手工实现等价规则）。
 *
 * <p>分层：app/support。</p>
 */
@Component
public class ImageSpecValidator {

    private static final Pattern NAME = Pattern.compile("^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?$");
    private static final Pattern DIGEST = Pattern.compile("^sha256:[a-f0-9]{64}$");
    private static final Pattern REPO = Pattern.compile("^[a-zA-Z0-9][a-zA-Z0-9._/-]*(:[a-zA-Z0-9._-]+)?(@sha256:[a-f0-9]{64})?$");
    private static final Pattern VERSION = Pattern.compile("^[0-9][0-9A-Za-z.+-]*$");
    /** 规范化基础镜像引用：public/base/<category>/<image> 或 public/engine/<name>（可带 registry 前缀与 tag/digest）。 */
    private static final Pattern CANONICAL_BASE = Pattern.compile(
            "^(?:[a-zA-Z0-9.-]+(:[0-9]+)?/)?public/(?:base/[a-z0-9-]+|engine)/"
                    + "[a-z0-9._-]+(/[a-z0-9._-]+)*(:[A-Za-z0-9._-]+)?(@sha256:[a-f0-9]{64})?$");
    /** 上游 registry host（如 nvcr.io、registry:5000）。 */
    private static final Pattern REGISTRY = Pattern.compile("^[a-zA-Z0-9.-]+(:[0-9]+)?$");
    /** 基础镜像引用（允许含 registry host:port 与外层 digest）。 */
    private static final Pattern BASE_REF = Pattern.compile("^[a-zA-Z0-9][a-zA-Z0-9._:/-]*(@sha256:[a-f0-9]{64})?$");

    private final ObjectMapper objectMapper;

    public ImageSpecValidator(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /**
     * 校验结果。
     *
     * @param errors   错误
     * @param warnings 警告
     */
    public record ValidationResult(List<String> errors, List<String> warnings) {
    }

    /**
     * 校验规约 JSON 字符串。
     *
     * @param specJson 规约 JSON
     * @return 校验结果
     */
    public ValidationResult validate(String specJson) {
        List<String> errors = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        JsonNode root;
        try {
            root = objectMapper.readTree(specJson);
        } catch (Exception ex) {  // noqa: BLE001
            errors.add("JSON 解析失败: " + ex.getMessage());
            return new ValidationResult(errors, warnings);
        }
        if (!"image.maas.io/v1".equals(root.path("apiVersion").asText())) {
            errors.add("apiVersion 必须为 image.maas.io/v1");
        }
        if (!"ImageSpec".equals(root.path("kind").asText())) {
            errors.add("kind 必须为 ImageSpec");
        }
        String name = root.path("metadata").path("name").asText("");
        if (!NAME.matcher(name).matches()) {
            errors.add("metadata.name 非法（小写字母/数字/中划线，≤63）: " + name);
        }
        JsonNode spec = root.path("spec");
        String baseImage = spec.path("baseImage").asText("");
        String origin = spec.path("baseImageOrigin").asText("");
        String registry = spec.path("baseImageRegistry").asText("");
        if (!origin.isBlank() && !"local".equals(origin) && !"public".equals(origin)) {
            errors.add("spec.baseImageOrigin 必须为 local|public: " + origin);
        }
        boolean hasHost = hasRegistryHost(baseImage);
        if (baseImage.isBlank() || !BASE_REF.matcher(baseImage).matches()) {
            errors.add("spec.baseImage 非法: " + baseImage);
        } else if ("public".equals(origin)) {
            if (CANONICAL_BASE.matcher(baseImage).matches() && !hasHost) {
                warnings.add("baseImageOrigin=public 但 baseImage 形如本地 public/ 引用，请确认: " + baseImage);
            }
            if (!registry.isBlank() && !REGISTRY.matcher(registry).matches()) {
                errors.add("spec.baseImageRegistry 非法（应为 host[:port]）: " + registry);
            }
        } else if ("local".equals(origin)) {
            if (!CANONICAL_BASE.matcher(baseImage).matches()) {
                errors.add("baseImageOrigin=local 需为规范化引用 public/base/<category>/<image> 或 public/engine/<name>: " + baseImage);
            } else if (hasHost) {
                errors.add("baseImageOrigin=local 不得包含 registry host（由运行时注入）: " + baseImage);
            }
            if (!registry.isBlank()) {
                errors.add("baseImageOrigin=local 不应设置 baseImageRegistry");
            }
        } else if (hasHost) {
            warnings.add("检测到带 host 的基础镜像，建议显式声明 baseImageOrigin=public: " + baseImage);
        } else if (!CANONICAL_BASE.matcher(baseImage).matches()) {
            errors.add("spec.baseImage 需为规范化引用 public/base/<category>/<image> 或 public/engine/<name>: " + baseImage);
        }
        String digest = spec.path("baseImageDigest").asText("");
        if (!digest.isBlank() && !DIGEST.matcher(digest).matches()) {
            errors.add("spec.baseImageDigest 格式非法");
        } else if (digest.isBlank() && !baseImage.contains("@sha256:")) {
            warnings.add("建议提供 spec.baseImageDigest 锁定基础镜像版本");
        }
        if (spec.path("platforms").isEmpty()) {
            errors.add("spec.platforms 不能为空");
        } else {
            spec.path("platforms").forEach(p -> {
                if (!p.asText().equals("linux/amd64") && !p.asText().equals("linux/arm64")) {
                    errors.add("不支持的平台: " + p.asText());
                }
            });
        }
        JsonNode build = spec.path("build");
        String mode = build.path("mode").asText("");
        if (!"structured".equals(mode) && !"dockerfile".equals(mode)) {
            errors.add("spec.build.mode 必须为 structured|dockerfile");
        }
        if ("dockerfile".equals(mode)) {
            JsonNode df = build.path("dockerfile");
            if (!df.hasNonNull("inline") && !df.hasNonNull("path")) {
                errors.add("dockerfile 模式需提供 dockerfile.inline 或 dockerfile.path");
            }
        }
        JsonNode python = build.path("python");
        String packageManager = python.path("packageManager").asText("");
        if (!packageManager.isBlank() && !"pip".equals(packageManager) && !"conda".equals(packageManager)) {
            errors.add("python.packageManager 必须为 pip|conda");
        }
        build.path("frameworks").forEach(fw -> {
            if (!fw.hasNonNull("name") || fw.path("name").asText().isBlank()) {
                errors.add("frameworks 条目缺少 name");
            }
            String ver = fw.path("version").asText("");
            if (!ver.isBlank() && !VERSION.matcher(ver).matches()) {
                errors.add("frameworks.version 格式非法: " + ver);
            }
            String method = fw.path("method").asText("");
            if (!method.isBlank() && !"pip".equals(method) && !"conda".equals(method)) {
                errors.add("frameworks.method 必须为 pip|conda");
            }
        });
        build.path("pip").forEach(p -> {
            if (!p.hasNonNull("name")) {
                errors.add("pip 条目缺少 name");
            }
            p.path("hashes").forEach(h -> {
                if (!DIGEST.matcher(h.asText()).matches()) {
                    errors.add("pip hash 需为 sha256:<64hex>");
                }
            });
        });
        build.path("files").forEach(f -> {
            String dest = f.path("dest").asText("");
            if (!dest.startsWith("/")) {
                errors.add("files.dest 必须为绝对路径: " + dest);
            }
            boolean hasSource = f.hasNonNull("source");
            boolean hasContent = f.hasNonNull("content");
            if (!hasSource && !hasContent) {
                errors.add("files 条目需提供 source 或 content: " + dest);
            }
            if (hasSource && hasContent) {
                warnings.add("files 同时提供 source 与 content，将以内联 content 为准: " + dest);
            }
        });
        build.path("postBuild").forEach(pb -> {
            boolean hasCmd = pb.hasNonNull("command");
            boolean hasShell = pb.hasNonNull("shell");
            if (!hasCmd && !hasShell) {
                errors.add("postBuild 条目需提供 command 或 shell");
            }
            if (hasCmd && hasShell) {
                errors.add("postBuild 条目 command 与 shell 互斥");
            }
        });
        JsonNode hc = spec.path("healthcheck");
        if (hc.hasNonNull("test")) {
            JsonNode test = hc.path("test");
            if (!test.isArray() || test.isEmpty()) {
                errors.add("healthcheck.test 不能为空");
            } else {
                String first = test.get(0).asText("");
                if (!"CMD".equals(first) && !"CMD-SHELL".equals(first) && !"NONE".equals(first)) {
                    errors.add("healthcheck.test 需以 CMD / CMD-SHELL / NONE 开头");
                }
            }
        }
        validateAccelerator(spec, build.path("frameworks"), baseImage, errors, warnings);
        JsonNode security = spec.path("security");
        if (security.hasNonNull("rootless") && !security.path("rootless").asBoolean()) {
            errors.add("security.rootless 必须为 true（builder 非特权）");
        }
        if ("egress-list".equals(security.path("network").asText()) && security.path("egressAllow").isEmpty()) {
            errors.add("security.network=egress-list 需提供 egressAllow");
        }
        JsonNode resources = spec.path("resources");
        if (resources.hasNonNull("cpu") && (resources.path("cpu").asDouble() < 0.1 || resources.path("cpu").asDouble() > 64)) {
            errors.add("resources.cpu 超出范围 [0.1,64]");
        }
        if (!spec.hasNonNull("license")) {
            warnings.add("建议提供 spec.license");
        }
        if (!spec.hasNonNull("source")) {
            warnings.add("建议提供 spec.source（mirror/rebuild/self-built）");
        }
        return new ValidationResult(errors, warnings);
    }

    /** 框架加速器后缀与基础镜像一致性（轻量跨字段校验）。 */
    private void validateAccelerator(JsonNode spec, JsonNode frameworks, String baseImage,
                                     List<String> errors, List<String> warnings) {
        if (!frameworks.isArray()) {
            return;
        }
        String base = baseImage == null ? "" : baseImage.toLowerCase(java.util.Locale.ROOT);
        String accel = spec.path("accelerator").asText("").toLowerCase(java.util.Locale.ROOT);
        String vendor = spec.path("vendor").asText("").toLowerCase(java.util.Locale.ROOT);
        boolean baseRocm = "rocm".equals(accel) || base.contains("rocm");
        boolean baseCuda = "cuda".equals(accel) || base.contains("cuda") || base.contains("cu12") || base.contains("cu11");
        boolean baseCpu = "cpu".equals(vendor) || "none".equals(accel) || base.contains("cpu");
        for (JsonNode fw : frameworks) {
            String sig = (fw.path("version").asText("") + " " + fw.path("source").asText(""))
                    .toLowerCase(java.util.Locale.ROOT);
            boolean fwCuda = sig.contains("cu1") || sig.contains("cuda");
            boolean fwRocm = sig.contains("rocm");
            boolean fwCpu = sig.contains("+cpu");
            if (fwRocm && (baseCuda || baseCpu)) {
                errors.add("framework " + fw.path("name").asText() + " 含 ROCm 但与基础镜像加速器不一致");
            } else if (fwCuda && (baseRocm || baseCpu)) {
                errors.add("framework " + fw.path("name").asText() + " 含 CUDA 但与基础镜像加速器不一致");
            } else if (fwCpu && (baseRocm || baseCuda)) {
                warnings.add("framework " + fw.path("name").asText() + " 为 CPU 版本，但基础镜像含加速器");
            }
        }
    }

    /** 首段是否含 registry host（. / : / localhost）。 */
    private static boolean hasRegistryHost(String ref) {
        if (ref == null || ref.isBlank()) {
            return false;
        }
        int slash = ref.indexOf('/');
        String first = slash < 0 ? ref : ref.substring(0, slash);
        return first.contains(".") || first.contains(":") || "localhost".equals(first);
    }
}
