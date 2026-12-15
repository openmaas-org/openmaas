/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.result.PageResult;
import com.maas.serving.adapter.web.dto.ImageGenQueueStatusResponse;
import com.maas.serving.adapter.web.dto.ModelServiceResponse;
import com.maas.serving.domain.entity.InferenceInstance;
import com.maas.serving.domain.repository.InferenceInstanceRepository;
import com.maas.serving.domain.vo.InferenceQuery;
import com.maas.serving.domain.vo.InstanceStatus;
import com.maas.serving.app.support.ServiceCatalogI18n;
import com.maas.serving.infrastructure.rpc.SpeechServiceCatalogClient;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 模型服务目录聚合服务。
 *
 * <p>分层：app/service。把推理端点与图片生成队列映射为统一服务元数据；
 * P1 先做只读聚合，不新增 model_service 表。</p>
 */
@Service
public class ModelServiceCatalogService {

    private static final int PAGE_SIZE = 1000;
    private static final int DEFAULT_CONTEXT = 16384;
    private static final int DEFAULT_MAX_TOKENS = 8192;

    private final InferenceInstanceRepository instanceRepository;
    private final ImageGenQueueStatusService queueStatusService;
    private final ObjectMapper objectMapper;
    private final SpeechServiceCatalogClient speechClient;
    private final ServiceCatalogI18n i18n;

    public ModelServiceCatalogService(InferenceInstanceRepository instanceRepository,
                                      ImageGenQueueStatusService queueStatusService,
                                      ObjectMapper objectMapper,
                                      SpeechServiceCatalogClient speechClient,
                                      ServiceCatalogI18n i18n) {
        this.instanceRepository = instanceRepository;
        this.queueStatusService = queueStatusService;
        this.objectMapper = objectMapper;
        this.speechClient = speechClient;
        this.i18n = i18n;
    }

    /**
     * 查询当前租户全部模型服务。
     *
     * @return 服务元数据列表
     */
    public List<ModelServiceResponse> list(Locale locale) {
        PageResult<InferenceInstance> page = instanceRepository.page(
                new InferenceQuery(null, null, null), 1, PAGE_SIZE);
        List<ModelServiceResponse> services = new ArrayList<>();
        for (InferenceInstance instance : page.records()) {
            services.add(toChatService(instance));
        }
        services.add(toImageGenService(queueStatusService.status(), locale));
        services.addAll(speechClient.list(locale).stream().map(this::toSpeechService).toList());
        return services;
    }

    /** 推理端点映射为 chat 服务。 */
    private ModelServiceResponse toChatService(InferenceInstance instance) {
        JsonNode cfg = parseConfig(instance.getConfigJson());
        int contextLength = intValue(cfg, "max_model_len", DEFAULT_CONTEXT);
        int maxOutputTokens = intValue(cfg, "max_tokens", DEFAULT_MAX_TOKENS);
        String engine = instance.getEngine() == null ? "" : instance.getEngine().wire();
        String precision = instance.getPrecision() == null ? "" : instance.getPrecision();
        String loraName = instance.getLoraName() == null ? "" : instance.getLoraName();
        String description = joinNonBlank(" · ", engine, precision, loraName);
        return new ModelServiceResponse(
                "inference:" + instance.getId(),
                revisionOf(instance),
                engine,
                instance.getName(),
                instance.getName(),
                description,
                "chat",
                List.of("text"),
                List.of("text"),
                "openai-chat",
                List.of("sync", "sse"),
                serviceStatus(instance.getStatus()),
                maturity(engine),
                new ModelServiceResponse.Health(
                        health(instance.getHealthStatus()),
                        instance.getLastHealthAt() == null ? null : instance.getLastHealthAt().toString(),
                        null),
                null,
                chatControls(cfg, maxOutputTokens),
                new ModelServiceResponse.Constraints(contextLength, maxOutputTokens, null),
                new ModelServiceResponse.History("conversation", true),
                new ModelServiceResponse.Artifacts(false, List.of()),
                defaultGovernance(List.of("request", "token", "concurrency")),
                new ModelServiceResponse.Ui("chat", "chat", 10),
                List.of(engine, precision, loraName).stream().filter(s -> !s.isBlank()).toList(),
                new ModelServiceResponse.Metadata(
                        "inference",
                        String.valueOf(instance.getId()),
                        engine,
                        instance.getBaseModelId() == null ? null : String.valueOf(instance.getBaseModelId()),
                        null,
                        contextLength,
                        maxOutputTokens,
                        requiresApiKey(instance),
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null));
    }

    /** 图片生成队列映射为 media_gen 服务。 */
    private ModelServiceResponse toImageGenService(ImageGenQueueStatusResponse queue, Locale locale) {
        boolean ready = queue.workerCount() > 0
                && (queue.maxQueueLen() <= 0
                || queue.queued() + queue.leased() + queue.loading() < queue.maxQueueLen());
        int queueDepth = (int) (queue.queued() + queue.leased() + queue.loading());
        int activeJobs = (int) (queue.running() + queue.postprocessing());
        String description = queue.workerCount() > 0
                ? i18n.imageGenDescription(queue.maxResolution(), locale)
                : i18n.imageGenUnavailable(locale);
        return new ModelServiceResponse(
                "imagegen",
                "imagegen:v1",
                "v1",
                "imagegen",
                i18n.imageGenTitle(locale),
                description,
                "media_gen",
                List.of("text"),
                List.of("image"),
                "native",
                List.of("async_job"),
                ready ? "ready" : "degraded",
                "beta",
                new ModelServiceResponse.Health(ready ? "healthy" : "unhealthy", null, null),
                new ModelServiceResponse.Capacity(queueDepth, activeJobs, queue.workerCount(),
                        (int) (queue.oldestQueuedSeconds() * 1000)),
                imageGenControls(),
                new ModelServiceResponse.Constraints(null, null, 4),
                new ModelServiceResponse.History("generation_job", false),
                new ModelServiceResponse.Artifacts(true, List.of("image")),
                defaultGovernance(List.of("image", "gpu_second", "concurrency")),
                new ModelServiceResponse.Ui("media_gen", "image", 20),
                List.of("imagegen", "media", "async"),
                new ModelServiceResponse.Metadata(
                        "imagegen",
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        queue.workerCount(),
                        queue.maxResolution(),
                        queue,
                        null,
                        null,
                        null,
                        null,
                        null));
    }

    /** 语音服务映射：ASR/TTS 共用 speech 能力，但 controls/产物不同。 */
    private ModelServiceResponse toSpeechService(SpeechServiceCatalogClient.SpeechService service) {
        boolean asr = "asr".equalsIgnoreCase(service.mode());
        List<ModelServiceResponse.Control> controls = asr
                ? List.of()
                : List.of(
                new ModelServiceResponse.Control("voiceId", "音色", "enum", "select",
                        defaultVoice(service.voices()), null, null, null, null, "speech", 10, false, false,
                        service.voices() == null ? List.of() : service.voices().stream()
                                .map(v -> new ModelServiceResponse.Option(v, voiceLabel(v))).toList()),
                new ModelServiceResponse.Control("speed", "语速", "number", "slider",
                        1.0, 0.7, 1.3, 0.1, null, "speech", 20, false, false, null));
        return new ModelServiceResponse(
                service.serviceId(),
                service.revisionId(),
                null,
                speechEndpointId(service),
                service.displayName(),
                service.description(),
                "speech",
                List.of(asr ? "audio" : "text"),
                List.of(asr ? "text" : "audio"),
                "native",
                List.of("async_job"),
                service.status(),
                "beta",
                new ModelServiceResponse.Health("ready".equals(service.status()) ? "healthy" : "unknown",
                        null, null),
                null,
                controls,
                null,
                new ModelServiceResponse.History("speech_job", false),
                new ModelServiceResponse.Artifacts(!asr, asr ? List.of() : List.of("audio")),
                new ModelServiceResponse.Governance("tenant",
                        List.of("request", "audio_second", "concurrency"),
                        new ModelServiceResponse.Retention(1, 1),
                        new ModelServiceResponse.Share(false, true, 0),
                        new ModelServiceResponse.Audit(true)),
                new ModelServiceResponse.Ui("speech", "speech", 30),
                List.of("speech", service.mode()),
                new ModelServiceResponse.Metadata("speech", null, service.mode(), null, null,
                        null, null, null, null, null, null, service.mode(),
                        service.language(), service.group(), service.order(),
                        service.commercialUse()));
    }

    /** 语音服务路由 ID：中文保持旧值，其余按语言拆分。 */
    private static String speechEndpointId(SpeechServiceCatalogClient.SpeechService service) {
        String language = service.language() == null ? "zh" : service.language().toLowerCase();
        String code = language.split("-")[0];
        return "speech-" + service.mode() + "-" + ("zh-cn".equals(language) ? "zh" : code);
    }

    /** 默认音色：目录首项；空目录回退中文女声。 */
    private static String defaultVoice(List<String> voices) {
        return voices == null || voices.isEmpty() ? "zf_001" : voices.get(0);
    }

    /** 音色展示名。 */
    private static String voiceLabel(String voiceId) {
        return switch (voiceId) {
            case "zf_001" -> "中文女声 001";
            case "zm_010" -> "中文男声 010";
            case "en_US-lessac-medium" -> "English · Lessac";
            case "en_US-amy-medium" -> "English · Amy";
            case "en_GB-alba-medium" -> "English · Alba";
            case "en_US-ryan-medium" -> "English · Ryan";
            case "fr_FR-siwis-medium" -> "Français · Siwis";
            case "ru_RU-irina-medium" -> "Русский · Irina";
            case "pt_BR-faber-medium" -> "Português · Faber";
            case "ar_JO-kareem-medium" -> "العربية · Kareem";
            case "de_DE-thorsten-medium" -> "Deutsch · Thorsten";
            case "es_ES-sharvard-medium" -> "Español · Sharvard";
            case "ja_JP-hi_fi_captain-medium" -> "日本語 · Hi-Fi Captain";
            case "ko_KR-kss-medium" -> "한국어 · KSS";
            case "it_IT-serena-medium" -> "Italiano · Serena";
            case "nl_NL-alex-medium" -> "Nederlands · Alex";
            case "pl_PL-gosia-medium" -> "Polski · Gosia";
            case "tr_TR-dfki-medium" -> "Türkçe · DFKI";
            case "vi_VN-vais1000-medium" -> "Tiếng Việt · VAIS 1000";
            case "cs_CZ-jirka-medium" -> "Čeština · Jirka";
            case "sv_SE-alma-medium" -> "Svenska · Alma";
            case "da_DK-talesyntese-medium" -> "Dansk · Talesyntese";
            case "no_NO-talesyntese-medium" -> "Norsk · Talesyntese";
            case "fa_IR-amir-medium" -> "فارسی · Amir";
            case "uk_UA-tetiana-high" -> "Українська · Tetiana";
            case "el_GR-rapunzelina-medium" -> "Ελληνικά · Rapunzelina";
            case "bg_BG-dimitar-medium" -> "Български · Dimitar";
            case "bn_BD-google-medium" -> "বাংলা · Google";
            case "ca_ES-upc_ona-medium" -> "Català · Ona";
            case "fi_FI-harri-medium" -> "Suomi · Harri";
            case "hu_HU-anna-medium" -> "Magyar · Anna";
            case "ro_RO-mihai-medium" -> "Română · Mihai";
            case "sk_SK-lili-medium" -> "Slovenčina · Lili";
            case "sl_SI-artur-medium" -> "Slovenščina · Artur";
            case "sq_AL-edon-medium" -> "Shqip · Edon";
            case "ur_PK-aegis_female-medium" -> "اردو · Aegis";
            case "ne_NP-chitwan-medium" -> "नेपाली · Chitwan";
            case "mr_IN-google-medium" -> "मराठी · Google";
            case "te_IN-padmavathi-medium" -> "తెలుగు · Padmavathi";
            case "he_IL-saspeech-medium" -> "עברית · SaSpeech";
            case "hi_IN-priyamvada-medium" -> "हिन्दी · Priyamvada";
            case "th_TH-tsync2-medium" -> "ไทย · TSync2";
            case "ku_TR-berfin_renas-medium" -> "Kurdî · Berfin";
            case "lb_LU-marylux-medium" -> "Lëtzebuergesch · Marylux";
            case "sr_RS-serbski_institut-medium" -> "Српски · Institut";
            case "cy_GB-bu_tts-medium" -> "Cymraeg · Bu TTS";
            case "et_EE-news-medium" -> "Eesti · News";
            case "eu_ES-maider-medium" -> "Euskara · Maider";
            case "kk_KZ-issai-high" -> "Қазақша · ISSAI";
            case "lv_LV-aivars-medium" -> "Latviešu · Aivars";
            default -> voiceId;
        };
    }

    /** 通用治理策略。 */
    private static ModelServiceResponse.Governance defaultGovernance(List<String> quotaDimensions) {
        return new ModelServiceResponse.Governance(
                "tenant",
                quotaDimensions,
                new ModelServiceResponse.Retention(7, 7),
                new ModelServiceResponse.Share(false, true, 0),
                new ModelServiceResponse.Audit(true));
    }

    /** Chat 参数控制。 */
    private List<ModelServiceResponse.Control> chatControls(JsonNode cfg, int maxOutputTokens) {
        double temperature = doubleValue(cfg, "temperature", 0.7);
        double topP = doubleValue(cfg, "top_p", 0.9);
        return List.of(
                new ModelServiceResponse.Control("temperature", "温度", "number", "slider",
                        temperature, 0D, 2D, 0.05D, null, "sampling", 10, false, false, null),
                new ModelServiceResponse.Control("top_p", "Top P", "number", "slider",
                        topP, 0D, 1D, 0.01D, null, "sampling", 20, false, false, null),
                new ModelServiceResponse.Control("max_tokens", "最大输出 Token", "integer", "number",
                        maxOutputTokens, 1D, (double) maxOutputTokens, null, null, "limits", 30,
                        false, false, null));
    }

    /** 图片生成参数控制。 */
    private static List<ModelServiceResponse.Control> imageGenControls() {
        return List.of(
                new ModelServiceResponse.Control("width", "宽度", "integer", "number",
                        1024, 256D, 2048D, 64D, "px", "canvas", 10, false, false, null),
                new ModelServiceResponse.Control("height", "高度", "integer", "number",
                        1024, 256D, 2048D, 64D, "px", "canvas", 20, false, false, null),
                new ModelServiceResponse.Control("steps", "采样步数", "integer", "slider",
                        30, 1D, 100D, 1D, null, "sampling", 30, false, false, null),
                new ModelServiceResponse.Control("cfg", "CFG Scale", "number", "slider",
                        7, 1D, 20D, 0.5D, null, "sampling", 40, false, false, null),
                new ModelServiceResponse.Control("seed", "随机种子", "seed", "seed",
                        null, null, null, null, null, "sampling", 50, false, false, null),
                new ModelServiceResponse.Control("scheduler", "采样器", "enum", "select",
                        "dpmpp-2m-karras", null, null, null, null, "sampling", 60, false, false,
                        List.of(
                                new ModelServiceResponse.Option("dpmpp-2m-karras", "DPM++ 2M Karras"),
                                new ModelServiceResponse.Option("euler", "Euler"),
                                new ModelServiceResponse.Option("euler-a", "Euler a"),
                                new ModelServiceResponse.Option("ddim", "DDIM"))));
    }

    /** 服务状态映射。 */
    private static String serviceStatus(InstanceStatus status) {
        if (status == null) {
            return "draft";
        }
        return switch (status) {
            case RUNNING -> "ready";
            case DEGRADED -> "degraded";
            case STOPPING -> "draining";
            case STOPPED -> "stopped";
            case FAILED -> "failed";
            case CREATING, DEPLOYING, UPGRADING -> "starting";
        };
    }

    /** 成熟度。 */
    private static String maturity(String engine) {
        if ("vllm".equalsIgnoreCase(engine)) {
            return "ga";
        }
        if ("llama-cpp".equalsIgnoreCase(engine)) {
            return "preview";
        }
        return "beta";
    }

    /** 健康状态。 */
    private static String health(String health) {
        return "healthy".equalsIgnoreCase(health) || "unhealthy".equalsIgnoreCase(health)
                ? health.toLowerCase() : "unknown";
    }

    /** 是否需要端点 API Key。 */
    private static boolean requiresApiKey(InferenceInstance instance) {
        boolean temporarilyOpen = "none".equalsIgnoreCase(instance.getAuthMode())
                && instance.getAuthDisabledUntil() != null
                && instance.getAuthDisabledUntil().isAfter(OffsetDateTime.now());
        return !temporarilyOpen;
    }

    /** 修订标识。 */
    private static String revisionOf(InferenceInstance instance) {
        if (instance.getUpdatedAt() != null) {
            return instance.getUpdatedAt().toString();
        }
        if (instance.getCreatedAt() != null) {
            return instance.getCreatedAt().toString();
        }
        return String.valueOf(instance.getId());
    }

    /** 解析 configJson。 */
    private JsonNode parseConfig(String configJson) {
        if (configJson == null || configJson.isBlank()) {
            return objectMapper.createObjectNode();
        }
        try {
            return objectMapper.readTree(configJson);
        } catch (Exception ex) {
            return objectMapper.createObjectNode();
        }
    }

    /** 读取整数配置。 */
    private static int intValue(JsonNode node, String key, int fallback) {
        JsonNode value = node.get(key);
        return value != null && value.isNumber() && value.asInt() > 0 ? value.asInt() : fallback;
    }

    /** 读取浮点配置。 */
    private static double doubleValue(JsonNode node, String key, double fallback) {
        JsonNode value = node.get(key);
        return value != null && value.isNumber() ? value.asDouble() : fallback;
    }

    /** 拼接非空字符串。 */
    private static String joinNonBlank(String sep, String... values) {
        return String.join(sep, java.util.Arrays.stream(values)
                .filter(v -> v != null && !v.isBlank()).toList());
    }
}
