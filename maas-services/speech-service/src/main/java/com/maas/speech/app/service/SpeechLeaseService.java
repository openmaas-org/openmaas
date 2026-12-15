/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.speech.app.service;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;

/** 单用户单语音会话 lease；Redis SET NX PX + 按 jobId 安全释放。 */
@Service
public class SpeechLeaseService {

    private static final String KEY_PREFIX = "maas:speech:lease:";
    private static final DefaultRedisScript<Long> RELEASE_SCRIPT = new DefaultRedisScript<>(
            "if redis.call('get', KEYS[1]) == ARGV[1] then "
                    + "return redis.call('del', KEYS[1]) else return 0 end", Long.class);

    private final StringRedisTemplate redis;

    public SpeechLeaseService(StringRedisTemplate redis) {
        this.redis = redis;
    }

    /** 获取 lease；同一用户已有任务时返回 false。 */
    public boolean acquire(long tenantId, String userId, long jobId, int ttlSeconds) {
        Boolean ok = redis.opsForValue().setIfAbsent(key(tenantId, userId), String.valueOf(jobId),
                Duration.ofSeconds(Math.max(30, ttlSeconds)));
        return Boolean.TRUE.equals(ok);
    }

    /** 仅当 lease 仍属于该任务时释放，避免误删新任务 lease。 */
    public void release(long tenantId, String userId, long jobId) {
        redis.execute(RELEASE_SCRIPT, List.of(key(tenantId, userId)), String.valueOf(jobId));
    }

    private static String key(long tenantId, String userId) {
        return KEY_PREFIX + tenantId + ":" + userId;
    }
}
