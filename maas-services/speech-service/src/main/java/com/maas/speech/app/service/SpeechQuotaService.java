/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.speech.app.service;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDate;

/** 音频秒数日额度；复用 console usage key，维度 audio_second。 */
@Service
public class SpeechQuotaService {

    private static final String KEY_PREFIX = "maas:console:usage:";
    private static final String FIELD = "audio_second";

    private final StringRedisTemplate redis;
    private final long dailyLimit;

    public SpeechQuotaService(StringRedisTemplate redis,
                              @Value("${maas.speech.quota.audio-seconds-per-day:3600}") long dailyLimit) {
        this.redis = redis;
        this.dailyLimit = Math.max(0, dailyLimit);
    }

    /** 预占音频秒数；超限时回滚并返回额度错误。 */
    public int reserve(long tenantId, String userId, int seconds) {
        if (seconds <= 0 || dailyLimit <= 0) {
            return 0;
        }
        Long used = redis.opsForHash().increment(key(tenantId, userId), FIELD, seconds);
        if (used != null && used > dailyLimit) {
            redis.opsForHash().increment(key(tenantId, userId), FIELD, -seconds);
            throw new BizException(ErrorCode.MODEL_SERVICE_QUOTA_EXCEEDED,
                    "今日语音额度不足");
        }
        return seconds;
    }

    /** 按实际秒数结算；delta 可为负（退款）。 */
    public void settle(long tenantId, String userId, int reserved, int actual) {
        if (dailyLimit <= 0) {
            return;
        }
        int delta = actual - reserved;
        if (delta != 0) {
            redis.opsForHash().increment(key(tenantId, userId), FIELD, delta);
        }
    }

    /** 失败/取消退款。 */
    public void release(long tenantId, String userId, int reserved) {
        if (dailyLimit <= 0 || reserved <= 0) {
            return;
        }
        redis.opsForHash().increment(key(tenantId, userId), FIELD, -reserved);
    }

    private static String key(long tenantId, String userId) {
        return KEY_PREFIX + tenantId + ":" + userId + ":" + LocalDate.now();
    }
}
