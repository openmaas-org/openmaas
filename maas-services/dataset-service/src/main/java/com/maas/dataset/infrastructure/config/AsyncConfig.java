/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.infrastructure.config;

import com.maas.common.core.tenant.TenantContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.TaskDecorator;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.ThreadPoolExecutor;

/**
 * 异步执行配置：把耗时操作（如数据集校验读回对象存储）移出请求线程。
 *
 * <p>分层：infrastructure。线程池有界，避免慢任务耗尽 Tomcat 工作线程；
 * TaskDecorator 传递 {@link TenantContext}，避免线程池串租户（否则 MyBatis 租户拦截器会写错 tenant_id）。</p>
 */
@Configuration
@EnableAsync
public class AsyncConfig {

    /** 数据集校验专用线程池（有界队列 + CallerRuns 背压，防任务丢失）。 */
    @Bean("datasetValidationExecutor")
    public ThreadPoolTaskExecutor datasetValidationExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(100);
        executor.setKeepAliveSeconds(60);
        executor.setThreadNamePrefix("ds-validate-");
        executor.setTaskDecorator(tenantTaskDecorator());
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
        executor.initialize();
        return executor;
    }

    /** 传递调用线程租户到异步线程，执行后清理。 */
    private TaskDecorator tenantTaskDecorator() {
        return runnable -> {
            long tenantId = TenantContext.getTenantId();
            return () -> {
                TenantContext.set(tenantId);
                try {
                    runnable.run();
                } finally {
                    TenantContext.clear();
                }
            };
        };
    }
}
