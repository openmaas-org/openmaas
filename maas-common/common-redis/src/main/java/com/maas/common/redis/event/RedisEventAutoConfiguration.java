/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.common.redis.event;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Redis 事件总线自动配置。
 *
 * <p>依赖 spring-boot-starter-data-redis 的自动配置（RedisConnectionFactory/StringRedisTemplate）。</p>
 */
@AutoConfiguration
@ConditionalOnClass(RedisMessageListenerContainer.class)
public class RedisEventAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public RedisMessageListenerContainer redisMessageListenerContainer(RedisConnectionFactory factory) {
        // 启动容错：Redis 暂不可用时不阻断应用启动（事件推送降级）。
        return new SafeRedisMessageListenerContainer(factory);
    }

    /** Redis 监听容器：启动失败仅告警，不抛出。 */
    static class SafeRedisMessageListenerContainer extends RedisMessageListenerContainer {
        private static final org.slf4j.Logger LOG =
                org.slf4j.LoggerFactory.getLogger(SafeRedisMessageListenerContainer.class);

        SafeRedisMessageListenerContainer(RedisConnectionFactory factory) {
            setConnectionFactory(factory);
        }

        @Override
        public void start() {
            try {
                super.start();
            } catch (Exception ex) {  // noqa: BLE001
                LOG.warn("redis event listener container not started (degraded): {}", ex.getMessage());
            }
        }
    }

    @Bean
    @ConditionalOnMissingBean
    public RedisEventBus redisEventBus(StringRedisTemplate template,
                                       RedisMessageListenerContainer container) {
        return new RedisEventBus(template, container);
    }

    @Bean
    @ConditionalOnMissingBean
    public DomainEventPublisher domainEventPublisher(
            RedisEventBus bus, ObjectMapper objectMapper,
            @Value("${maas.events.channel:maas:events}") String channel) {
        return new DomainEventPublisher(bus, objectMapper, channel);
    }
}
