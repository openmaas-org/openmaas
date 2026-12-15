/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.assistant;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 在线助手「智伴」服务入口。
 *
 * <p>分层：bootstrap。schema=assistant；P0 提供会话/消息持久化、模型配置与 SSE 对话。</p>
 */
@SpringBootApplication
@EnableScheduling
@MapperScan("com.maas.assistant.infrastructure.persistence.mapper")
public class AssistantServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(AssistantServiceApplication.class, args);
    }
}
