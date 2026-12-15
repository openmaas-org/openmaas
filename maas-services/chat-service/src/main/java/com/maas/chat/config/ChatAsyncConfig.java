/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/** 对话编排线程池（M0.0 单实例）。 */
@Configuration
public class ChatAsyncConfig {

    /**
     * 对话 turn 执行器。
     *
     * @return 线程池
     */
    @Bean("chatTurnExecutor")
    public ThreadPoolTaskExecutor chatTurnExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(20);
        executor.setThreadNamePrefix("chat-turn-");
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.initialize();
        return executor;
    }

    /**
     * 翻译任务执行器；不阻塞 LLM/TTS 主链路。
     *
     * @return 线程池
     */
    @Bean("chatTranslationExecutor")
    public ThreadPoolTaskExecutor chatTranslationExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(2);
        executor.setQueueCapacity(50);
        executor.setThreadNamePrefix("chat-translate-");
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.initialize();
        return executor;
    }

    /**
     * 图片/媒体任务执行器；与对话 turn 隔离，避免长时间轮询饿死聊天。
     *
     * @return 线程池
     */
    @Bean("chatMediaExecutor")
    public ThreadPoolTaskExecutor chatMediaExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(100);
        executor.setThreadNamePrefix("chat-media-");
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.initialize();
        return executor;
    }
}
