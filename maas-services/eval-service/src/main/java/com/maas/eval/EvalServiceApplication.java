/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.eval;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableAsync;

/** eval-service 启动类。 */
@SpringBootApplication
@EnableAsync
@MapperScan("com.maas.eval.infrastructure.persistence.mapper")
public class EvalServiceApplication {

    /** 入口。 */
    public static void main(String[] args) {
        SpringApplication.run(EvalServiceApplication.class, args);
    }
}
