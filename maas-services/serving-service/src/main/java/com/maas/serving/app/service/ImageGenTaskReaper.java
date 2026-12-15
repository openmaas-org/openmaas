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
 * 图像生成任务租约回收器（ADR-0018）。
 *
 * <p>分层：app。只处理 lease_until 过期的非终态任务；条件更新避免覆盖心跳。</p>
 */
@Component
public class ImageGenTaskReaper {

    private final ImageGenTaskService taskService;
    private final boolean enabled;
    private final int batch;

    public ImageGenTaskReaper(ImageGenTaskService taskService,
                           @Value("${maas.imagegen.reaper.enabled:true}") boolean enabled,
                           @Value("${maas.imagegen.reaper.batch:50}") int batch) {
        this.taskService = taskService;
        this.enabled = enabled;
        this.batch = Math.max(1, batch);
    }

    /** 每 15 秒扫描一次过期租约。 */
    @Scheduled(initialDelayString = "${maas.imagegen.reaper.initial-delay-ms:10000}",
            fixedDelayString = "${maas.imagegen.reaper.interval-ms:15000}")
    public void reap() {
        if (!enabled) {
            return;
        }
        try {
            taskService.reapExpired(batch);
        } catch (Exception ignored) {
            // 后台回收失败不影响主流程；异常由 service 日志记录
        }
    }
}
