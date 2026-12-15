/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.serving.adapter.web.dto.InferenceChatRequest;
import com.maas.serving.domain.entity.InferenceInstance;
import com.maas.serving.domain.entity.InferenceRoute;
import com.maas.serving.domain.repository.InferenceInstanceRepository;
import com.maas.serving.infrastructure.rpc.SchedulerPolicyClient;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

/**
 * 推理对话转发服务（app 层）。
 *
 * <p>分层：app。把 OpenAI 兼容请求转发到实例 endpoint；支持非流式与 SSE 流式，
 * 并输出不含 prompt 内容的结构化请求日志。</p>
 */
@Service
public class InferenceChatService {

    /** 平台会话流式完成回调；由 adapter 记录额度与审计。 */
    public interface ConsoleStreamObserver {
        void onComplete(int promptTokens, int completionTokens);
        void onError(String message);
    }

    private static final Logger log = LoggerFactory.getLogger(InferenceChatService.class);
    /** 端点未配置输出上限时的兜底值。 */
    private static final int DEFAULT_MAX_TOKENS = 8192;

    private final InferenceInstanceRepository instanceRepository;
    private final InferenceRouteService routeService;
    private final InferenceRouteQualityService qualityService;
    private final InferenceCommandService commandService;
    private final SchedulerPolicyClient policyClient;
    private final InferenceStatsService statsService;
    private final RestClient client;
    private final HttpClient streamClient;
    /** 流式转发专用线程池，避免阻塞公共 ForkJoinPool。 */
    private final ExecutorService streamExecutor;
    private final ObjectMapper objectMapper;
    private final long timeoutMs;
    private final int maxTokens;
    private final int maxInputChars;

    public InferenceChatService(InferenceInstanceRepository instanceRepository,
                                InferenceRouteService routeService,
                                InferenceRouteQualityService qualityService,
                                InferenceCommandService commandService,
                                SchedulerPolicyClient policyClient,
                                InferenceStatsService statsService,
                                ObjectMapper objectMapper,
                                @Value("${maas.serving.chat.timeout-ms:60000}") long timeoutMs,
                                @Value("${maas.serving.chat.max-tokens:8192}") int maxTokens,
                                @Value("${maas.serving.chat.max-input-chars:200000}") int maxInputChars) {
        this.instanceRepository = instanceRepository;
        this.routeService = routeService;
        this.qualityService = qualityService;
        this.commandService = commandService;
        this.policyClient = policyClient;
        this.statsService = statsService;
        this.objectMapper = objectMapper;
        this.timeoutMs = Math.max(1000, timeoutMs);
        this.maxTokens = Math.max(1, maxTokens);
        this.maxInputChars = Math.max(1, maxInputChars);
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout((int) this.timeoutMs);
        factory.setReadTimeout((int) this.timeoutMs);
        this.client = RestClient.builder().requestFactory(factory).build();
        this.streamClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(this.timeoutMs)).build();
        this.streamExecutor = new ThreadPoolExecutor(
                4, 32, 60L, TimeUnit.SECONDS, new ArrayBlockingQueue<>(256),
                runnable -> {
                    Thread thread = new Thread(runnable, "inference-stream");
                    thread.setDaemon(true);
                    return thread;
                });
    }

    /**
     * 非流式转发。
     *
     * @param request 对话请求
     * @param apiKey  端点 API Key
     * @return OpenAI 兼容响应
     */
    public JsonNode chat(InferenceChatRequest request, String apiKey) {
        return chat(request, apiKey, false);
    }

    /**
     * 平台会话非流式转发（JWT + inference:read，不校验端点 API Key）。
     *
     * @param request 对话请求
     * @return OpenAI 兼容响应
     */
    public JsonNode chatConsole(InferenceChatRequest request) {
        return chat(request, null, true);
    }

    private JsonNode chat(InferenceChatRequest request, String apiKey, boolean console) {
        ReadyTarget target = requireReady(request, apiKey, console);
        InferenceInstance instance = target.instance();
        ObjectNode body = buildBody(request, instance, false);
        String url = trimSlash(instance.getEndpointUrl()) + "/chat/completions";
        long start = System.currentTimeMillis();
        int promptTokens = 0;
        int completionTokens = 0;
        boolean success = false;
        statsService.beginRequest(instance.getId());
        try {
            String raw = client.post().uri(url).contentType(MediaType.APPLICATION_JSON)
                    .body(body.toString()).retrieve().body(String.class);
            JsonNode result = objectMapper.readTree(raw == null ? "{}" : raw);
            JsonNode usage = result.path("usage");
            promptTokens = usage.path("prompt_tokens").asInt(0);
            completionTokens = usage.path("completion_tokens").asInt(0);
            success = true;
            log.info("[INFER CHAT] endpoint={} model={} stream=false inputChars={} maxTokens={} latencyMs={} status=ok promptTokens={} completionTokens={}",
                    instance.getId(), request.model(), body.toString().length(), body.path("max_tokens").asInt(),
                    System.currentTimeMillis() - start, promptTokens, completionTokens);
            qualityService.evaluateRules(target.route(), instance.getId(), target.branch(),
                    target.sessionId(), responseText(result),
                    result.path("choices").path(0).path("finish_reason").asText(""),
                    result.path("choices").path(0).path("message").path("tool_calls"));
            qualityService.maybeSample(target.route(), instance.getId(), target.branch(),
                    target.sessionId(), promptText(request), responseText(result));
            return result;
        } catch (org.springframework.web.client.RestClientResponseException ex) {
            log.info("[INFER CHAT] endpoint={} stream=false latencyMs={} status=http_{}",
                    instance.getId(), System.currentTimeMillis() - start, ex.getStatusCode().value());
            if (ex.getStatusCode().value() == 503) {
                throw new BizException(ErrorCode.INVALID_PARAM, "端点已休眠（cold），请先唤醒（wake）");
            }
            throw new BizException(ErrorCode.INTERNAL_ERROR,
                    "运行时返回错误: " + ex.getStatusCode() + " " + ex.getResponseBodyAsString());
        } catch (BizException ex) {
            throw ex;
        } catch (Exception ex) {
            log.info("[INFER CHAT] endpoint={} stream=false latencyMs={} status=error error={}",
                    instance.getId(), System.currentTimeMillis() - start, ex.getMessage());
            throw new BizException(ErrorCode.INTERNAL_ERROR, "推理调用失败: " + ex.getMessage());
        } finally {
            statsService.recordRequest(instance.getId(), System.currentTimeMillis() - start,
                    success, promptTokens, completionTokens, 0);
            statsService.endRequest(instance.getId());
        }
    }

    /**
     * 创建 SSE 流式响应；鉴权/冷启动校验在创建 emitter 前完成。
     *
     * @param request 对话请求
     * @param apiKey  端点 API Key
     * @return SseEmitter
     */
    public SseEmitter stream(InferenceChatRequest request, String apiKey) {
        return stream(request, apiKey, false);
    }

    /**
     * 平台会话流式转发（JWT + inference:read，不校验端点 API Key）。
     *
     * @param request 对话请求
     * @return SseEmitter
     */
    public SseEmitter streamConsole(InferenceChatRequest request, ConsoleStreamObserver observer) {
        return stream(request, null, true, observer);
    }

    private SseEmitter stream(InferenceChatRequest request, String apiKey, boolean console) {
        return stream(request, apiKey, console, null);
    }

    private SseEmitter stream(InferenceChatRequest request, String apiKey, boolean console,
                              ConsoleStreamObserver observer) {
        ReadyTarget target = requireReady(request, apiKey, console);
        InferenceInstance instance = target.instance();
        ObjectNode body = buildBody(request, instance, true);
        SseEmitter emitter = new SseEmitter(timeoutMs);
        long start = System.currentTimeMillis();
        statsService.beginRequest(instance.getId());
        try {
            streamExecutor.execute(() -> forwardStream(target, body, promptText(request),
                    emitter, start, observer));
        } catch (RejectedExecutionException ex) {
            statsService.endRequest(instance.getId());
            emitter.completeWithError(ex);
            throw new BizException(ErrorCode.INTERNAL_ERROR, "推理并发已满，请稍后重试");
        } catch (Exception ex) {
            statsService.endRequest(instance.getId());
            throw ex;
        }
        return emitter;
    }

    private void forwardStream(ReadyTarget target, ObjectNode body, String prompt,
                               SseEmitter emitter, long start, ConsoleStreamObserver observer) {
        InferenceInstance instance = target.instance();
        String url = trimSlash(instance.getEndpointUrl()) + "/chat/completions";
        StringBuilder content = new StringBuilder();
        boolean success = false;
        boolean recorded = false;
        int[] usageTokens = {0, 0};
        long[] ttftMs = {0};
        String[] finishReason = {""};
        AtomicBoolean closed = new AtomicBoolean(false);
        AtomicReference<Stream<String>> upstream = new AtomicReference<>();
        Runnable closeAction = () -> closeUpstream(upstream, closed);
        emitter.onCompletion(closeAction);
        emitter.onTimeout(() -> {
            closeAction.run();
            try {
                emitter.complete();
            } catch (Exception ignored) {
                // 已结束或已断开
            }
        });
        emitter.onError(ex -> closeAction.run());
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofMillis(timeoutMs))
                    .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                    .POST(HttpRequest.BodyPublishers.ofString(body.toString())).build();
            HttpResponse<Stream<String>> response = streamClient.send(request,
                    HttpResponse.BodyHandlers.ofLines());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                emitter.send(SseEmitter.event().name("error")
                        .data("runtime status=" + response.statusCode()));
                emitter.complete();
                log.info("[INFER CHAT] endpoint={} stream=true latencyMs={} status=http_{}",
                        instance.getId(), System.currentTimeMillis() - start, response.statusCode());
                return;
            }
            try (Stream<String> lines = response.body()) {
                upstream.set(lines);
                if (closed.get()) {
                    return;
                }
                lines.forEach(line -> {
                    if (closed.get()) {
                        throw new IllegalStateException("client disconnected");
                    }
                    try {
                        if (line == null || line.isBlank()) {
                            return;
                        }
                        String payload = line.startsWith("data:") ? line.substring(5).trim() : line;
                        if (payload.startsWith("{")) {
                            try {
                                JsonNode event = objectMapper.readTree(payload);
                                JsonNode usage = event.path("usage");
                                if (!usage.isMissingNode()) {
                                    usageTokens[0] = usage.path("prompt_tokens").asInt(usageTokens[0]);
                                    usageTokens[1] = usage.path("completion_tokens").asInt(usageTokens[1]);
                                }
                                String delta = event.path("choices").path(0)
                                        .path("delta").path("content").asText("");
                                if (!delta.isEmpty()) {
                                    content.append(delta);
                                    if (ttftMs[0] == 0) {
                                        ttftMs[0] = System.currentTimeMillis() - start;
                                    }
                                }
                                String reason = event.path("choices").path(0)
                                        .path("finish_reason").asText("");
                                if (!reason.isEmpty()) {
                                    finishReason[0] = reason;
                                }
                            } catch (Exception ignored) {  // noqa: S110 - 非 JSON 分片忽略
                            }
                        }
                        emitter.send(SseEmitter.event().data(payload));
                    } catch (Exception ex) {  // noqa: BLE001 - 客户端断开
                        throw new IllegalStateException(ex);
                    }
                });
            }
            success = true;
            statsService.recordRequest(instance.getId(), System.currentTimeMillis() - start,
                    true, usageTokens[0], usageTokens[1], ttftMs[0]);
            statsService.endRequest(instance.getId());
            recorded = true;
            notifyComplete(observer, usageTokens[0], usageTokens[1]);
            qualityService.evaluateRules(target.route(), instance.getId(), target.branch(),
                    target.sessionId(), content.toString(), finishReason[0], null);
            qualityService.maybeSample(target.route(), instance.getId(), target.branch(),
                    target.sessionId(), prompt, content.toString());
            if (!closed.get()) {
                emitter.complete();
            }
            log.info("[INFER CHAT] endpoint={} model={} stream=true inputChars={} maxTokens={} latencyMs={} status=ok",
                    instance.getId(), body.path("model").asText(""), body.toString().length(),
                    body.path("max_tokens").asInt(), System.currentTimeMillis() - start);
        } catch (Exception ex) {  // noqa: BLE001
            closeAction.run();
            notifyError(observer, ex.getMessage());
            try {
                emitter.completeWithError(ex);
            } catch (Exception ignored) {
                // 客户端已断开或 emitter 已结束
            }
            log.info("[INFER CHAT] endpoint={} stream=true latencyMs={} status=error error={}",
                    instance.getId(), System.currentTimeMillis() - start, ex.getMessage());
        } finally {
            closeAction.run();
            if (!recorded) {
                statsService.recordRequest(instance.getId(), System.currentTimeMillis() - start,
                        success, usageTokens[0], usageTokens[1], ttftMs[0]);
                statsService.endRequest(instance.getId());
            }
        }
    }

    /**
     * 关闭上游 SSE 流（幂等）；客户端断开/超时/异常时立即释放连接。
     *
     * @param upstream 上游流引用
     * @param closed   关闭标记
     */
    private static void closeUpstream(AtomicReference<Stream<String>> upstream,
                                      AtomicBoolean closed) {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        Stream<String> stream = upstream.getAndSet(null);
        if (stream != null) {
            try {
                stream.close();
            } catch (Exception ignored) {
                // 关闭失败不覆盖主流程
            }
        }
    }

    /**
     * 解析实际端点：显式 endpointId 或 routeId + sessionId。
     *
     * @param request 对话请求
     * @return 解析结果
     */
    private ResolvedTarget resolveTarget(InferenceChatRequest request) {
        if (request.endpointId() != null && request.routeId() != null) {
            throw new BizException(ErrorCode.INVALID_PARAM, "endpointId 与 routeId 不能同时指定");
        }
        if (request.routeId() == null) {
            if (request.endpointId() == null) {
                throw new BizException(ErrorCode.INVALID_PARAM, "endpointId 或 routeId 必填");
            }
            return new ResolvedTarget(request.endpointId(), null, null, "endpoint");
        }
        if (request.sessionId() == null || request.sessionId().isBlank()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "routeId 模式需要 sessionId");
        }
        InferenceRouteService.ResolveResult result =
                routeService.resolve(request.routeId(), request.sessionId());
        log.info("[INFER ROUTE] route={} session={} endpoint={} branch={} weight={}",
                request.routeId(), request.sessionId(), result.endpointId(),
                result.branch(), result.canaryWeight());
        return new ResolvedTarget(result.endpointId(), routeService.get(request.routeId()),
                request.sessionId(), result.branch());
    }

    private ReadyTarget requireReady(InferenceChatRequest request, String apiKey, boolean console) {
        ResolvedTarget target = resolveTarget(request);
        InferenceInstance instance = instanceRepository.findById(target.endpointId())
                .orElseThrow(() -> new BizException(ErrorCode.INFERENCE_ENDPOINT_NOT_FOUND, "推理实例不存在"));
        if (!console && !instance.isAuthDisabled() && !commandService.verifyApiKey(instance.getId(), apiKey)) {
            throw new BizException(ErrorCode.UNAUTHORIZED, "端点 API Key 无效或已撤销");
        }
        if (instance.getStatus() != com.maas.serving.domain.vo.InstanceStatus.RUNNING
                || instance.getEndpointUrl() == null || instance.getEndpointUrl().isBlank()) {
            autoWakeIfEnabled(instance);
            throw new BizException(ErrorCode.INVALID_PARAM, "端点未就绪（cold），请先唤醒（wake）");
        }
        return new ReadyTarget(instance, target.route(), target.sessionId(), target.branch());
    }

    /** 解析后的端点与路由上下文。 */
    private record ResolvedTarget(Long endpointId, InferenceRoute route, String sessionId,
                                  String branch) {
    }

    /** 已就绪的转发目标。 */
    private record ReadyTarget(InferenceInstance instance, InferenceRoute route, String sessionId,
                               String branch) {
    }

    /** 提取最后一条 user 文本，供 judge 使用。 */
    private static String promptText(InferenceChatRequest request) {
        if (request.messages() != null && request.messages().isArray()) {
            for (int i = request.messages().size() - 1; i >= 0; i--) {
                JsonNode message = request.messages().get(i);
                if ("user".equals(message.path("role").asText())) {
                    JsonNode content = message.path("content");
                    return content.isTextual() ? content.asText() : content.toString();
                }
            }
        }
        return request.prompt() == null ? "" : request.prompt();
    }

    /** 提取非流式响应文本，供 judge 使用。 */
    private static String responseText(JsonNode result) {
        return result == null ? "" : result.path("choices").path(0)
                .path("message").path("content").asText("");
    }

    private static void notifyComplete(ConsoleStreamObserver observer, int prompt, int completion) {
        if (observer == null) {
            return;
        }
        try {
            observer.onComplete(prompt, completion);
        } catch (Exception ignored) {
            // 治理回调不得影响响应完成
        }
    }

    private static void notifyError(ConsoleStreamObserver observer, String message) {
        if (observer == null) {
            return;
        }
        try {
            observer.onError(message == null ? "" : message);
        } catch (Exception ignored) {
            // 治理回调不得影响错误返回
        }
    }

    private ObjectNode buildBody(InferenceChatRequest request, InferenceInstance instance, boolean stream) {
        ObjectNode body = objectMapper.createObjectNode();
        body.put("model", request.model() == null ? "" : request.model());
        if (request.messages() != null && !request.messages().isNull()) {
            body.set("messages", request.messages());
        } else {
            body.putArray("messages").addObject()
                    .put("role", "user")
                    .put("content", request.prompt() == null ? "" : request.prompt());
        }
        Integer configured = com.maas.serving.app.support.InferConfig.maxTokens(
                instance.getConfigJson());
        int max = request.maxTokens() == null
                ? (configured == null ? DEFAULT_MAX_TOKENS : configured)
                : request.maxTokens();
        if (max > maxTokens) {
            throw new BizException(ErrorCode.INVALID_PARAM, "maxTokens 超过限制: " + maxTokens);
        }
        body.put("max_tokens", max);
        body.put("temperature", request.temperature() == null ? 0.7 : request.temperature());
        if (request.topP() != null) {
            body.put("top_p", request.topP());
        }
        if (request.seed() != null) {
            body.put("seed", request.seed());
        }
        if (body.toString().length() > maxInputChars) {
            throw new BizException(ErrorCode.INVALID_PARAM, "请求内容超过限制: " + maxInputChars);
        }
        if (stream) {
            body.put("stream", true);
        }
        return body;
    }

    /**
     * 若策略开启 wake_on_request，则触发自动唤醒（受并发上限约束）。
     */
    private void autoWakeIfEnabled(InferenceInstance instance) {
        SchedulerPolicyClient.Policy policy = policyClient.endpointPolicy(String.valueOf(instance.getId()));
        if (!policy.wakeOnRequest()) {
            return;
        }
        if (instance.getStatus() == com.maas.serving.domain.vo.InstanceStatus.CREATING
                || instance.getStatus() == com.maas.serving.domain.vo.InstanceStatus.DEPLOYING
                || instance.getStatus() == com.maas.serving.domain.vo.InstanceStatus.STOPPING) {
            throw new BizException(ErrorCode.INVALID_PARAM, "端点正在唤醒/停止中，请稍后重试");
        }
        commandService.wake(instance.getId());
        statsService.recordColdWake(instance.getId());
        log.info("[SERVICE] auto-wake endpoint={} triggered by request", instance.getId());
        throw new BizException(ErrorCode.INVALID_PARAM, "已触发自动唤醒，请稍后重试");
    }

    private static String trimSlash(String url) {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    /** 应用关闭时停止流式转发线程。 */
    @PreDestroy
    public void shutdown() {
        streamExecutor.shutdownNow();
    }
}
