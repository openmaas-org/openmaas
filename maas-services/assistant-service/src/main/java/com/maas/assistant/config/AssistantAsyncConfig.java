/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.assistant.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 智伴异步配置：SSE 对话执行线程池。
 *
 * <p>分层：bootstrap/config。租户上下文由调用方在提交前捕获、任务内设置/清理。</p>
 */
@Configuration
public class AssistantAsyncConfig {

    /**
     * SSE 对话线程池（守护线程，固定 8 线程）。
     *
     * @return 执行器
     */
    @Bean(destroyMethod = "shutdown")
    public ExecutorService assistantChatExecutor() {
        AtomicInteger seq = new AtomicInteger(1);
        ThreadFactory factory = runnable -> {
            Thread thread = new Thread(runnable, "assistant-chat-" + seq.getAndIncrement());
            thread.setDaemon(true);
            return thread;
        };
        return Executors.newFixedThreadPool(8, factory);
    }
}
