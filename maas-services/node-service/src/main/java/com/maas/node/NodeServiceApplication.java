/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 节点代理与运行时组件编排服务入口。
 *
 * <p>分层：bootstrap。schema=node；承接 /ws/node-agent 与节点/组件管理。</p>
 */
@SpringBootApplication
@EnableScheduling
@MapperScan("com.maas.node.infrastructure.persistence.mapper")
public class NodeServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(NodeServiceApplication.class, args);
    }
}
