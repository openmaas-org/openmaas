/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.scheduler;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * GPU 资源管理与调度服务入口。
 *
 * <p>分层：bootstrap。schema=gpu；M1 提供只读可见性，后续提供分配/释放/抢占/迁移。</p>
 */
@SpringBootApplication
@EnableScheduling
@MapperScan("com.maas.scheduler.infrastructure.persistence.mapper")
public class SchedulerServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(SchedulerServiceApplication.class, args);
    }
}
