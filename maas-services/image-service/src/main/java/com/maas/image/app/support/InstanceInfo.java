/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.support;

import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** 当前 image-service 执行实例标识（用于拉取日志/任务记录执行器）。 */
@Component
public class InstanceInfo {

    private static final Logger log = LoggerFactory.getLogger(InstanceInfo.class);

    private final String id;
    private final String host;

    public InstanceInfo(@Value("${maas.instance.id:}") String id,
                        @Value("${maas.instance.host:}") String host) {
        this.id = (id == null || id.isBlank()) ? defaultId() : id;
        this.host = (host == null || host.isBlank()) ? this.id : host;
    }

    /** 实例标识。 */
    public String id() {
        return id;
    }

    /** 所在主机/节点。 */
    public String host() {
        return host;
    }

    private static String defaultId() {
        String env = System.getenv("HOSTNAME");
        if (env != null && !env.isBlank()) {
            return env;
        }
        try {
            return java.net.InetAddress.getLocalHost().getHostName();
        } catch (Exception ex) {  // noqa: BLE001
            return "image-service";
        }
    }

    /** 启动打印执行器标识。 */
    @PostConstruct
    public void announce() {
        log.info("[IMAGE SERVICE] instance={} host={}", id, host);
    }
}
