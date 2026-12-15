/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.service;

import com.maas.image.domain.repository.BaseImageRepository;
import com.maas.image.domain.vo.BaseImage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.List;

/** 入门推荐集预拉：首次启动将未本地化的推荐镜像加入拉取队列（可关闭）。 */
@Component
@Order(2)
public class BaseImageStarterPrefetcher implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(BaseImageStarterPrefetcher.class);

    private final BaseImageRepository repository;
    private final ImagePullService pullService;
    private final boolean enabled;

    public BaseImageStarterPrefetcher(BaseImageRepository repository, ImagePullService pullService,
                                      @Value("${maas.image.pull.starter-on-boot:true}") boolean enabled) {
        this.repository = repository;
        this.pullService = pullService;
        this.enabled = enabled;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!enabled) {
            return;
        }
        List<BaseImage> recommended = repository.page(0, 500, null, null).stream()
                .filter(BaseImage::recommended)
                .filter(b -> b.localRef() == null || b.localRef().isBlank())
                .filter(b -> b.pullStatus() == null || "registered".equals(b.pullStatus()))
                .toList();
        for (BaseImage image : recommended) {
            try {
                pullService.pull(image.id());
            } catch (Exception ex) {  // noqa: BLE001
                log.warn("[IMAGE PREFETCH] enqueue failed {}: {}", image.name(), ex.getMessage());
            }
        }
        if (!recommended.isEmpty()) {
            log.info("[IMAGE PREFETCH] enqueued {} recommended image(s)", recommended.size());
        }
    }
}
