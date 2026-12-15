/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 图像生成调度定时器（ADR-0018/0019）。
 *
 * <p>分层：app。默认每 1 秒触发一次；只做派发，不维护第二套状态。</p>
 */
@Component
public class ImageGenDispatcher {

    private final ImageGenDispatchService dispatchService;
    private final boolean enabled;

    public ImageGenDispatcher(ImageGenDispatchService dispatchService,
                              @Value("${maas.imagegen.dispatch.enabled:true}") boolean enabled) {
        this.dispatchService = dispatchService;
        this.enabled = enabled;
    }

    /** 周期派发 queued 任务。 */
    @Scheduled(initialDelayString = "${maas.imagegen.dispatch.initial-delay-ms:1000}",
            fixedDelayString = "${maas.imagegen.dispatch.interval-ms:1000}")
    public void tick() {
        if (!enabled) {
            return;
        }
        try {
            dispatchService.dispatch();
        } catch (Exception ex) {  // noqa: BLE001 - 调度失败不拖垮服务
            // 具体异常由 dispatchService 记录；此处保持定时器存活
        }
    }
}
