/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.service;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.web.security.UserContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 平台体验额度：按租户 + 用户 + 自然日统计请求、图片、Token、GPU 秒。
 *
 * <p>分层：app/service。只约束平台内体验入口；外部 API Key 调用仍走端点鉴权与限流。
 * 请求/图片在调用前预扣并校验，Token/GPU 在调用完成后记账，下一次请求预检时拦截。
 * Redis 不可用时 fail-open，避免体验入口被基础设施故障整体阻断。</p>
 */
@Service
public class ConsoleQuotaService {

    private static final Logger log = LoggerFactory.getLogger(ConsoleQuotaService.class);
    private static final String KEY_PREFIX = "maas:console:usage:";
    private static final Duration KEY_TTL = Duration.ofDays(2);
    private static final String FIELD_REQUEST = "request";
    private static final String FIELD_IMAGE = "image";
    private static final String FIELD_TOKEN = "token";
    private static final String FIELD_GPU_SECOND = "gpu_second";

    private final StringRedisTemplate redis;
    private final long dailyRequestLimit;
    private final long dailyImageLimit;
    private final long dailyTokenLimit;
    private final long dailyGpuSecondLimit;
    /** 独立流水线账号：使用独立的日额度，不与人类体验用户共享。 */
    private final Set<String> pipelineUserIds;
    private final long pipelineRequestLimit;
    private final long pipelineImageLimit;
    private final long pipelineTokenLimit;
    private final long pipelineGpuSecondLimit;

    /** 测试/兼容构造：不启用流水线独立额度。 */
    public ConsoleQuotaService(StringRedisTemplate redis, long dailyRequestLimit,
                               long dailyImageLimit, long dailyTokenLimit,
                               long dailyGpuSecondLimit) {
        this(redis, dailyRequestLimit, dailyImageLimit, dailyTokenLimit,
                dailyGpuSecondLimit, "", 0, 0, 0, 0);
    }

    @Autowired
    public ConsoleQuotaService(StringRedisTemplate redis,
                               @Value("${maas.serving.console.daily-request-limit:500}")
                               long dailyRequestLimit,
                               @Value("${maas.serving.console.daily-image-limit:100}")
                               long dailyImageLimit,
                               @Value("${maas.serving.console.daily-token-limit:2000000}")
                               long dailyTokenLimit,
                               @Value("${maas.serving.console.daily-gpu-seconds-limit:36000}")
                               long dailyGpuSecondLimit,
                               @Value("${maas.serving.console.pipeline-user-ids:}")
                               String pipelineUserIds,
                               @Value("${maas.serving.console.pipeline-daily-request-limit:1000}")
                               long pipelineRequestLimit,
                               @Value("${maas.serving.console.pipeline-daily-image-limit:200}")
                               long pipelineImageLimit,
                               @Value("${maas.serving.console.pipeline-daily-token-limit:4000000}")
                               long pipelineTokenLimit,
                               @Value("${maas.serving.console.pipeline-daily-gpu-seconds-limit:240000}")
                               long pipelineGpuSecondLimit) {
        this.redis = redis;
        this.dailyRequestLimit = Math.max(0, dailyRequestLimit);
        this.dailyImageLimit = Math.max(0, dailyImageLimit);
        this.dailyTokenLimit = Math.max(0, dailyTokenLimit);
        this.dailyGpuSecondLimit = Math.max(0, dailyGpuSecondLimit);
        this.pipelineUserIds = Arrays.stream(pipelineUserIds == null ? new String[0] : pipelineUserIds.split(","))
                .map(String::trim).filter(s -> !s.isBlank()).collect(Collectors.toUnmodifiableSet());
        this.pipelineRequestLimit = Math.max(0, pipelineRequestLimit);
        this.pipelineImageLimit = Math.max(0, pipelineImageLimit);
        this.pipelineTokenLimit = Math.max(0, pipelineTokenLimit);
        this.pipelineGpuSecondLimit = Math.max(0, pipelineGpuSecondLimit);
    }

    /**
     * 预检并消费一次体验调用额度。
     *
     * @param images 本次预计图片数（Chat=0，生图=1）
     */
    public void checkAndConsume(int images) {
        if (allDisabled()) {
            return;
        }
        UserContext context = UserContext.get();
        if (context == null || context.getUserId() == null || context.getUserId().isBlank()) {
            return;
        }
        // 平台管理员使用高额度，避免依赖会变化的数据库数字 ID；流水线账号按用户名匹配。
        boolean privileged = UserContext.isPlatformAdmin()
                || pipelineUserIds.contains(context.getUserId());
        long requestLimit = privileged ? pipelineRequestLimit : dailyRequestLimit;
        long imageLimit = privileged ? pipelineImageLimit : dailyImageLimit;
        long tokenLimit = privileged ? pipelineTokenLimit : dailyTokenLimit;
        long gpuLimit = privileged ? pipelineGpuSecondLimit : dailyGpuSecondLimit;
        String key = key(context.getTenantId(), context.getUserId());
        try {
            HashOperations<String, Object, Object> hash = redis.opsForHash();
            Long requestCount = hash.increment(key, FIELD_REQUEST, 1L);
            Long imageCount = images > 0 ? hash.increment(key, FIELD_IMAGE, images) : null;
            redis.expire(key, KEY_TTL);
            Map<Object, Object> usage = hash.entries(key);
            long tokens = number(usage.get(FIELD_TOKEN));
            long gpuSeconds = number(usage.get(FIELD_GPU_SECOND));
            if (exceeds(requestCount, requestLimit)
                    || exceeds(imageCount, imageLimit)
                    || exceeds(tokens, tokenLimit)
                    || exceeds(gpuSeconds, gpuLimit)) {
                hash.increment(key, FIELD_REQUEST, -1L);
                if (images > 0) {
                    hash.increment(key, FIELD_IMAGE, -images);
                }
                throw new BizException(ErrorCode.MODEL_SERVICE_QUOTA_EXCEEDED,
                        "今日模型体验额度已用完");
            }
        } catch (BizException ex) {
            throw ex;
        } catch (Exception ex) {
            log.warn("[CONSOLE QUOTA] redis unavailable, fail-open: {}", ex.getMessage());
        }
    }

    /**
     * 记录 Token 用量；调用后记账，不阻断已完成的响应。
     *
     * @param tokens 本次输入+输出 Token
     */
    public void addTokens(long tokens) {
        UserContext context = UserContext.get();
        if (context == null) {
            return;
        }
        addTokens(context.getTenantId(), context.getUserId(), tokens);
    }

    /**
     * 以显式用户记录 Token 用量（用于异步流式回调）。
     *
     * @param tenantId 租户
     * @param userId   用户
     * @param tokens   Token 数
     */
    public void addTokens(Long tenantId, String userId, long tokens) {
        if (dailyTokenLimit <= 0 || tokens <= 0 || tenantId == null
                || userId == null || userId.isBlank()) {
            return;
        }
        increment(tenantId, userId, FIELD_TOKEN, tokens);
    }

    /**
     * 记录图片任务 GPU 秒数（终态调用）。
     *
     * @param tenantId 租户
     * @param userId   创建者
     * @param seconds  GPU 秒数
     */
    public void addGpuSeconds(Long tenantId, String userId, long seconds) {
        if (dailyGpuSecondLimit <= 0 || seconds <= 0 || tenantId == null
                || userId == null || userId.isBlank()) {
            return;
        }
        increment(tenantId, userId, FIELD_GPU_SECOND, seconds);
    }

    private void increment(Long tenantId, String userId, String field, long delta) {
        try {
            String key = key(tenantId, userId);
            redis.opsForHash().increment(key, field, delta);
            redis.expire(key, KEY_TTL);
        } catch (Exception ex) {
            log.warn("[CONSOLE QUOTA] redis unavailable, usage not recorded: {}", ex.getMessage());
        }
    }

    private boolean allDisabled() {
        return dailyRequestLimit <= 0 && dailyImageLimit <= 0
                && dailyTokenLimit <= 0 && dailyGpuSecondLimit <= 0
                && pipelineRequestLimit <= 0 && pipelineImageLimit <= 0
                && pipelineTokenLimit <= 0 && pipelineGpuSecondLimit <= 0;
    }

    private static boolean exceeds(Long value, long limit) {
        return limit > 0 && value != null && value > limit;
    }

    private static boolean exceeds(long value, long limit) {
        return limit > 0 && value >= limit;
    }

    private static long number(Object value) {
        if (value == null) {
            return 0L;
        }
        try {
            return Long.parseLong(String.valueOf(value));
        } catch (NumberFormatException ex) {
            return 0L;
        }
    }

    private static String key(Long tenantId, String userId) {
        return KEY_PREFIX + tenantId + ":" + userId + ":" + LocalDate.now();
    }
}
