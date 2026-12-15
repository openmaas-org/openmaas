/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.service;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.web.security.UserContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.LocalDate;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 平台体验多维额度测试。 */
class ConsoleQuotaServiceTest {

    @AfterEach
    void clear() {
        UserContext.clear();
    }

    @Test
    void rejectsOverRequestLimitAndRestoresCounter() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        HashOperations<String, Object, Object> hash = mock(HashOperations.class);
        when(redis.opsForHash()).thenReturn(hash);
        when(hash.increment(anyString(), eq("request"), eq(1L))).thenReturn(1L, 2L, 3L);
        when(hash.entries(anyString())).thenReturn(Map.of());
        UserContext.set(new UserContext("1", "admin", "USER", 0L));
        ConsoleQuotaService service = new ConsoleQuotaService(redis, 2, 10, 1000, 3600);

        assertDoesNotThrow(() -> service.checkAndConsume(0));
        assertDoesNotThrow(() -> service.checkAndConsume(0));
        BizException ex = assertThrows(BizException.class, () -> service.checkAndConsume(0));
        assertEquals(ErrorCode.MODEL_SERVICE_QUOTA_EXCEEDED, ex.getErrorCode());
        verify(hash).increment(key(), "request", -1L);
    }

    @Test
    void rejectsImageLimit() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        HashOperations<String, Object, Object> hash = mock(HashOperations.class);
        when(redis.opsForHash()).thenReturn(hash);
        when(hash.increment(anyString(), eq("request"), eq(1L))).thenReturn(1L);
        when(hash.increment(anyString(), eq("image"), eq(1L))).thenReturn(2L);
        when(hash.entries(anyString())).thenReturn(Map.of("token", "0", "gpu_second", "0"));
        UserContext.set(new UserContext("1", "admin", "USER", 0L));
        ConsoleQuotaService service = new ConsoleQuotaService(redis, 10, 1, 1000, 3600);

        BizException ex = assertThrows(BizException.class, () -> service.checkAndConsume(1));
        assertEquals(ErrorCode.MODEL_SERVICE_QUOTA_EXCEEDED, ex.getErrorCode());
        verify(hash).increment(key(), "image", -1L);
    }

    @Test
    void disabledLimitDoesNotTouchRedis() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ConsoleQuotaService service = new ConsoleQuotaService(redis, 0, 0, 0, 0);
        assertDoesNotThrow(() -> service.checkAndConsume(0));
    }

    private static String key() {
        return "maas:console:usage:0:1:" + LocalDate.now();
    }

    @Test
    void platformAdminUsesPrivilegedQuotaWithoutNumericIdConfiguration() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        HashOperations<String, Object, Object> hash = mock(HashOperations.class);
        when(redis.opsForHash()).thenReturn(hash);
        when(hash.increment(anyString(), eq("request"), eq(1L))).thenReturn(1L);
        when(hash.increment(anyString(), eq("image"), eq(3L))).thenReturn(3L);
        when(hash.entries(anyString())).thenReturn(Map.of());
        UserContext.set(new UserContext("admin", "admin", UserContext.ROLE_PLATFORM_ADMIN, 0L));
        ConsoleQuotaService service = new ConsoleQuotaService(
                redis, 10, 1, 1000, 3600, "", 1000, 300, 4_000_000, 240_000);

        assertDoesNotThrow(() -> service.checkAndConsume(3));
    }
}
