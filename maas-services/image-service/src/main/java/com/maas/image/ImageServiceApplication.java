/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * image-service 启动类（ADR-0010）。
 *
 * <p>置于根包 {@code com.maas.image}，组件扫描覆盖 adapter/app/domain/infrastructure。</p>
 */
@SpringBootApplication
@EnableScheduling
@MapperScan("com.maas.image.infrastructure.persistence.mapper")
public class ImageServiceApplication {

    /**
     * 应用入口。
     *
     * @param args 启动参数
     */
    public static void main(String[] args) {
        SpringApplication.run(ImageServiceApplication.class, args);
    }
}
