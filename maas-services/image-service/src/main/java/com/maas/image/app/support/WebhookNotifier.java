/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.support;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.Map;

/** 预留通知：拉取/扫描事件回调（配置 webhook 后生效）。 */
@Component
public class WebhookNotifier {

    private static final Logger log = LoggerFactory.getLogger(WebhookNotifier.class);

    private final String webhookUrl;

    public WebhookNotifier(@Value("${maas.image.notify.webhook:}") String webhookUrl) {
        this.webhookUrl = webhookUrl;
    }

    /**
     * 异步（尽力）发送事件。
     *
     * @param event   事件名（image.pull / image.scan）
     * @param payload 负载
     */
    public void notify(String event, Map<String, Object> payload) {
        if (webhookUrl == null || webhookUrl.isBlank()) {
            return;
        }
        try {
            RestClient.create().post().uri(webhookUrl)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("event", event, "payload", payload))
                    .retrieve().toBodilessEntity();
        } catch (Exception ex) {  // noqa: BLE001
            log.warn("[IMAGE NOTIFY] webhook failed event={}: {}", event, ex.getMessage());
        }
    }
}
