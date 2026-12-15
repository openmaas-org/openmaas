/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * pipeline-service 启动类。
 *
 * <p>分层：根包下 adapter/app/domain/infrastructure；租户与安全由 common-web/common-mybatis 自动配置。</p>
 */
@SpringBootApplication
@EnableScheduling
@MapperScan("com.maas.pipeline.infrastructure.persistence.mapper")
public class PipelineApplication {

    /**
     * 应用入口。
     *
     * @param args 启动参数
     */
    public static void main(String[] args) {
        SpringApplication.run(PipelineApplication.class, args);
    }
}
