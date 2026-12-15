/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.infrastructure.rpc;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 源站元数据查询（HuggingFace / ModelScope），用于注册界面自动填充。
 *
 * <p>分层：infrastructure。只读、匿名；不可达/私有/解析失败返回 known=false 并给提示。
 * 外部调用较慢，结果带 TTL 缓存（成功 10min / 失败 30s）以减少重复请求。</p>
 */
@Component
public class SourceMetaClient {

    /** 成功结果缓存 10 分钟。 */
    private static final long SUCCESS_TTL_MS = 10 * 60_000L;
    /** 失败结果短缓存 30s，避免瞬时故障被长期缓存。 */
    private static final long FAILURE_TTL_MS = 30_000L;

    private final RestClient hf;
    private final RestClient ms;
    private final ObjectMapper objectMapper;
    private final ConcurrentHashMap<String, MetaCache> metaCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, RevisionCache> revisionCache = new ConcurrentHashMap<>();

    /** 元数据缓存项。 */
    private record MetaCache(SourceMeta value, long at, long ttlMs) {
    }

    /** 版本列表缓存项。 */
    private record RevisionCache(List<String> value, long at, long ttlMs) {
    }

    public SourceMetaClient(@Value("${maas.hf.endpoint:https://hf-mirror.com}") String hfEndpoint,
                            @Value("${maas.modelscope.endpoint:https://modelscope.cn}") String msEndpoint,
                            ObjectMapper objectMapper) {
        SimpleClientHttpRequestFactory f1 = new SimpleClientHttpRequestFactory();
        f1.setConnectTimeout(5000);
        f1.setReadTimeout(10000);
        this.hf = RestClient.builder().baseUrl(hfEndpoint).requestFactory(f1).build();
        SimpleClientHttpRequestFactory f2 = new SimpleClientHttpRequestFactory();
        f2.setConnectTimeout(5000);
        f2.setReadTimeout(10000);
        this.ms = RestClient.builder().baseUrl(msEndpoint).requestFactory(f2).build();
        this.objectMapper = objectMapper;
    }

    /**
     * 查询源站元数据。
     *
     * @param source   hf/modelscope
     * @param repoId   仓库 ID（Org/Model）
     * @param revision 版本，可空
     * @return 归一化元数据
     */
    public SourceMeta query(String source, String repoId, String revision) {
        String key = source + "|" + repoId + "|" + revision;
        long now = System.currentTimeMillis();
        MetaCache cached = metaCache.get(key);
        if (cached != null && now - cached.at < cached.ttlMs) {
            return cached.value;
        }
        SourceMeta meta = doQuery(source, repoId, revision);
        metaCache.put(key, new MetaCache(meta, now, meta.known() ? SUCCESS_TTL_MS : FAILURE_TTL_MS));
        return meta;
    }


    /** 定期清理元数据/版本缓存，避免长期运行无界增长。 */
    @org.springframework.scheduling.annotation.Scheduled(
            fixedDelayString = "${maas.base-model.source-cache-clean-ms:300000}")
    public void cleanupCache() {
        long cutoff = System.currentTimeMillis() - 30 * 60_000L;
        metaCache.entrySet().removeIf(entry -> entry.getValue().at() < cutoff);
        revisionCache.entrySet().removeIf(entry -> entry.getValue().at() < cutoff);
    }

    private SourceMeta doQuery(String source, String repoId, String revision) {
        boolean msSource = "modelscope".equalsIgnoreCase(source);
        try {
            return msSource ? msMeta(repoId, revision) : hfMeta(repoId, revision);
        } catch (Exception ex) {  // noqa: BLE001
            return unknown(msSource ? "modelscope" : "hf", repoId, revision,
                    "源站不可达或仓库不存在：" + ex.getMessage());
        }
    }

    /**
     * 查询源站版本（分支/tag）；带 TTL 缓存。
     *
     * @param source  hf/modelscope
     * @param repoId  仓库 ID
     * @return 版本列表（不可达返回空）
     */
    public java.util.List<String> revisions(String source, String repoId) {
        String key = source + "|" + repoId;
        long now = System.currentTimeMillis();
        RevisionCache cached = revisionCache.get(key);
        if (cached != null && now - cached.at < cached.ttlMs) {
            return cached.value;
        }
        List<String> out = doRevisions(source, repoId);
        revisionCache.put(key, new RevisionCache(out, now, out.isEmpty() ? FAILURE_TTL_MS : SUCCESS_TTL_MS));
        return out;
    }

    private java.util.List<String> doRevisions(String source, String repoId) {
        if ("modelscope".equalsIgnoreCase(source)) {
            return java.util.List.of();
        }
        try {
            JsonNode root = objectMapper.readTree(
                    hf.get().uri("/api/models/" + repoId + "/refs").retrieve().body(String.class));
            java.util.List<String> out = new java.util.ArrayList<>();
            for (String key : java.util.List.of("branches", "tags")) {
                JsonNode arr = root.path(key);
                if (arr.isArray()) {
                    arr.forEach(n -> {
                        String nm = n.path("name").asText("");
                        if (!nm.isBlank()) {
                            out.add(nm);
                        }
                    });
                }
            }
            return out;
        } catch (Exception ex) {  // noqa: BLE001
            return java.util.List.of();
        }
    }

    private SourceMeta hfMeta(String repoId, String revision) throws Exception {
        String uri = "/api/models/" + repoId + "?blobs=true"
                + (revision == null || revision.isBlank() ? "" : "&revision=" + revision);
        JsonNode root = objectMapper.readTree(hf.get().uri(uri).retrieve().body(String.class));
        JsonNode config = root.path("config");
        if (!config.has("hidden_size") && !config.has("num_hidden_layers")) {
            JsonNode raw = rawConfig(repoId, revision);
            if (raw != null && raw.isObject()) {
                config = raw;
            }
        }
        JsonNode card = root.path("cardData");
        List<String> tags = strList(root.path("tags"));
        String license = card.path("license").asText(card.path("license_name").asText(null));
        String name = card.path("model_name").asText(null);
        if (name == null) {
            name = repoId.contains("/") ? repoId.substring(repoId.indexOf('/') + 1) : repoId;
        }
        String weightFormat = weightFormat(root.path("siblings"));
        String quant = quantFormat(config.path("quantization_config"));
        String bits = quantBits(config.path("quantization_config"));
        long total = totalBytes(root.path("siblings"));
        String pipeline = root.path("pipeline_tag").asText(null);
        Integer hidden = intOrNull(config.path("hidden_size"));
        Integer heads = intOrNull(config.path("num_attention_heads"));
        Integer headDim = intOrNull(config.path("head_dim"));
        if (headDim == null && hidden != null && heads != null && heads > 0) {
            headDim = hidden / heads;
        }
        String family = config.path("model_type").asText(null);
        if (family == null && root.path("architectures").isArray() && !root.path("architectures").isEmpty()) {
            family = root.path("architectures").get(0).asText(null);
        }
        return new SourceMeta(true, null, "hf", repoId, revision, name,
                root.path("author").asText(null), pipeline, root.path("library_name").asText(null),
                tags, license, commercialOk(license), buildDescription(pipeline, tags),
                family, scaleFromName(name), null,
                intOrNull(config.path("max_position_embeddings")),
                intOrNull(config.path("num_hidden_layers")),
                intOrNull(config.path("num_key_value_heads")), headDim, hidden,
                config.path("tokenizer_class").asText(null), quant, weightFormat,
                longOrNull(root.path("downloads")), longOrNull(root.path("likes")),
                root.path("createdAt").asText(null), root.path("lastModified").asText(null),
                bits, total);
    }

    private SourceMeta msMeta(String repoId, String revision) throws Exception {
        JsonNode body = objectMapper.readTree(ms.get().uri("/api/v1/models/" + repoId)
                .retrieve().body(String.class));
        JsonNode root = body.has("Data") ? body.path("Data") : body;
        List<String> tags = strList(root.path("Tags"));
        List<String> tasks = strList(root.path("Tasks"));
        String license = root.path("License").asText(null);
        String name = root.path("Name").asText(null);
        String chinese = root.path("ChineseName").asText(null);
        String description = root.path("Description").asText(null);
        if (description == null || description.isBlank()) {
            description = buildDescription(tasks.isEmpty() ? null : String.join(",", tasks), tags);
        }
        return new SourceMeta(true, null, "modelscope", repoId, revision, name,
                null, tasks.isEmpty() ? null : tasks.get(0), root.path("framework").asText(null),
                tags, license, commercialOk(license), description,
                root.path("ModelType").asText(null), scaleFromName(chinese == null ? name : chinese), null,
                null, null, null, null, null, null, "none", null,
                null, null, null, null, "none", null);
    }

    /** 兜底读取仓库原始 config.json（补充架构字段）。 */
    private JsonNode rawConfig(String repoId, String revision) {
        try {
            String rev = revision == null || revision.isBlank() ? "main" : revision;
            String body = hf.get().uri("/" + repoId + "/raw/" + rev + "/config.json")
                    .retrieve().body(String.class);
            return objectMapper.readTree(body);
        } catch (Exception ex) {  // noqa: BLE001
            return null;
        }
    }

    private String weightFormat(JsonNode siblings) {
        if (!siblings.isArray()) {
            return null;
        }
        boolean safetensors = false;
        boolean bin = false;
        boolean gguf = false;
        for (JsonNode s : siblings) {
            String n = s.path("rfilename").asText("");
            if (n.endsWith(".safetensors")) {
                safetensors = true;
            } else if (n.endsWith(".gguf")) {
                gguf = true;
            } else if (n.endsWith(".bin") || n.endsWith(".pt") || n.endsWith(".pth")) {
                bin = true;
            }
        }
        if (safetensors) {
            return "safetensors";
        }
        if (gguf) {
            return "gguf";
        }
        return bin ? "bin" : null;
    }

    private String quantBits(JsonNode quant) {
        if (quant.isMissingNode() || quant.isNull()) {
            return "none";
        }
        for (String key : java.util.List.of("bits", "wbits", "quant_bits")) {
            if (quant.hasNonNull(key)) {
                return String.valueOf(quant.path(key).asInt());
            }
        }
        if (quant.path("load_in_4bit").asBoolean(false)) {
            return "4";
        }
        if (quant.path("load_in_8bit").asBoolean(false)) {
            return "8";
        }
        return "none";
    }

    private long totalBytes(JsonNode siblings) {
        long total = 0;
        if (siblings.isArray()) {
            for (JsonNode s : siblings) {
                long size = s.path("size").asLong(0);
                if (size > 0) {
                    total += size;
                }
            }
        }
        return total;
    }

    private String quantFormat(JsonNode quant) {
        if (quant.isMissingNode() || quant.isNull()) {
            return "none";
        }
        String method = quant.path("quant_method").asText(quant.path("quantization_method").asText(null));
        if (method == null) {
            return "none";
        }
        String m = method.toLowerCase(Locale.ROOT);
        if (m.contains("gptq")) {
            return "gptq";
        }
        if (m.contains("awq")) {
            return "awq";
        }
        if (m.contains("bitsandbytes") || m.contains("bnb")) {
            return "bnb";
        }
        return m;
    }

    private String scaleFromName(String name) {
        if (name == null) {
            return null;
        }
        var m = java.util.regex.Pattern.compile("(?i)(\\d+(?:\\.\\d+)?)\\s*B(?!\\w)").matcher(name);
        return m.find() ? m.group(1) + "B" : null;
    }

    private Boolean commercialOk(String license) {
        if (license == null || license.isBlank()) {
            return null;
        }
        String l = license.toLowerCase(Locale.ROOT);
        for (String ok : List.of("apache", "mit", "bsd", "cc0", "cc-by", "mpl", "unlicense", "wtfpl", "openrail")) {
            if (l.contains(ok)) {
                return true;
            }
        }
        return false;
    }

    private String buildDescription(String pipeline, List<String> tags) {
        List<String> parts = new ArrayList<>();
        if (pipeline != null && !pipeline.isBlank()) {
            parts.add(pipeline);
        }
        if (tags != null && !tags.isEmpty()) {
            parts.add(String.join(", ", tags.subList(0, Math.min(5, tags.size()))));
        }
        return parts.isEmpty() ? null : String.join(" · ", parts);
    }

    private List<String> strList(JsonNode arr) {
        List<String> out = new ArrayList<>();
        if (arr.isArray()) {
            arr.forEach(n -> {
                if (n.isTextual() && !n.asText().isBlank()) {
                    out.add(n.asText());
                }
            });
        }
        return out;
    }

    private Integer intOrNull(JsonNode n) {
        return n != null && n.isNumber() ? n.asInt() : null;
    }

    private Long longOrNull(JsonNode n) {
        return n != null && n.isNumber() ? n.asLong() : null;
    }

    private SourceMeta unknown(String source, String repoId, String revision, String note) {
        return new SourceMeta(false, note, source, repoId, revision,
                null, null, null, null, List.of(), null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null, null, null,
                null, null);
    }

    /**
     * 归一化源站元数据。
     */
    public record SourceMeta(boolean known, String note, String source, String repoId, String revision,
                             String suggestedName, String author, String pipelineTag, String libraryName,
                             List<String> tags, String licenseType, Boolean commercialOk, String description,
                             String family, String parameterScale, Long parameterCount,
                             Integer contextLength, Integer numLayers, Integer numKvHeads, Integer headDim,
                             Integer hiddenSize, String tokenizer, String quantFormat, String weightFormat,
                             Long downloads, Long likes, String createdAt, String lastModified,
                             String quantBits, Long totalBytes) {
    }
}
