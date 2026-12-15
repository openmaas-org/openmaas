/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * serving-service 启动类。
 *
 * <p>置于根包 {@code com.maas.serving}，确保组件扫描覆盖各层。</p>
 */
@SpringBootApplication
@EnableScheduling
@MapperScan("com.maas.serving.infrastructure.persistence.mapper")
public class ServingServiceApplication {

    /**
     * 应用入口。
     *
     * @param args 启动参数
     */
    public static void main(String[] args) {
        SpringApplication.run(ServingServiceApplication.class, args);
    }
}
