/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * training-orchestration 启动类。
 *
 * <p>置于根包 {@code com.maas.training}，确保组件扫描覆盖 adapter/app/domain/infrastructure；
 * common-web/common-mybatis 通过自动配置生效。</p>
 */
@SpringBootApplication
@EnableScheduling
@MapperScan("com.maas.training.infrastructure.persistence.mapper")
public class TrainingOrchestrationApplication {

    /**
     * 应用入口。
     *
     * @param args 启动参数
     */
    public static void main(String[] args) {
        SpringApplication.run(TrainingOrchestrationApplication.class, args);
    }
}
