/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.maas.serving.domain.entity.InferenceRoute;
import jakarta.annotation.PreDestroy;
import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Canary 回滚告警：可配置 webhook；未配置时只落 WARN 日志。
 *
 * <p>分层：app。异步发送，失败不影响回滚事务。</p>
 */
@Service
public class InferenceRouteAlertNotifier {

    private static final Logger log = LoggerFactory.getLogger(InferenceRouteAlertNotifier.class);

    private final ObjectMapper objectMapper;
    private final ObjectProvider<JavaMailSender> mailSender;
    private final RestClient client;
    private final ExecutorService executor;
    private final String webhook;
    private final String email;
    private final String mailFrom;
    private final String smtpHost;
    private final String webhookSecret;
    private final int maxAttempts;
    private final long retryBackoffMs;

    public InferenceRouteAlertNotifier(
            ObjectMapper objectMapper,
            ObjectProvider<JavaMailSender> mailSender,
            @Value("${maas.serving.route.alert-webhook:}") String webhook,
            @Value("${maas.serving.route.alert-email:${spring.mail.username:${MAAS_ALERT_MAIL_FROM:}}}") String email,
            @Value("${spring.mail.username:${MAAS_ALERT_MAIL_FROM:}}") String mailFrom,
            @Value("${spring.mail.host:${MAAS_ALERT_SMTP_HOST:}}") String smtpHost,
            @Value("${maas.serving.route.alert-timeout-ms:3000}") int timeoutMs,
            @Value("${maas.serving.route.alert-webhook-secret:}") String webhookSecret,
            @Value("${maas.serving.route.alert-webhook-attempts:3}") int maxAttempts,
            @Value("${maas.serving.route.alert-webhook-backoff-ms:1000}") long retryBackoffMs) {
        this.objectMapper = objectMapper;
        this.mailSender = mailSender;
        this.webhook = webhook == null ? "" : webhook.trim();
        this.email = email == null ? "" : email.trim();
        this.mailFrom = mailFrom == null ? "" : mailFrom;
        this.smtpHost = smtpHost == null ? "" : smtpHost;
        this.webhookSecret = webhookSecret == null ? "" : webhookSecret.trim();
        this.maxAttempts = Math.max(1, maxAttempts);
        this.retryBackoffMs = Math.max(1, retryBackoffMs);
        int timeout = Math.max(500, timeoutMs);
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(timeout);
        factory.setReadTimeout(timeout);
        this.client = RestClient.builder().requestFactory(factory).build();
        this.executor = new ThreadPoolExecutor(1, 2, 60L, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(128),
                runnable -> {
                    Thread thread = new Thread(runnable, "route-alert");
                    thread.setDaemon(true);
                    return thread;
                });
    }

    /** 异步通知回滚。 */
    public void rollback(InferenceRoute route, String eventType, String reason, String metricsJson) {
        ObjectNode body = objectMapper.createObjectNode();
        body.put("type", "canary_rollback");
        body.put("event", eventType);
        body.put("tenantId", route.getTenantId());
        body.put("routeId", route.getId());
        body.put("routeName", route.getName());
        body.put("profile", route.getGatePolicyJson());
        body.put("reason", reason);
        body.put("weight", route.getCanaryWeight());
        body.put("status", route.getStatus());
        body.put("timestamp", OffsetDateTime.now().toString());
        if (metricsJson != null) {
            body.put("metrics", metricsJson);
        }
        if (webhook.isBlank() && email.isBlank()) {
            log.warn("[ROUTE ALERT] canary rollback route={} event={} reason={} notify=disabled",
                    route.getId(), eventType, reason);
            return;
        }
        try {
            executor.execute(() -> {
                if (!webhook.isBlank()) {
                    post(body);
                }
                if (!email.isBlank()) {
                    sendEmail(route, eventType, reason);
                }
            });
        } catch (Exception ex) {
            log.warn("[ROUTE ALERT] enqueue failed route={} error={}", route.getId(), ex.getMessage());
        }
    }

    /** 发送回滚邮件；SMTP 未配置时跳过。 */
    private void sendEmail(InferenceRoute route, String eventType, String reason) {
        JavaMailSender sender = mailSender.getIfAvailable();
        if (sender == null || smtpHost.isBlank()) {
            log.warn("[ROUTE ALERT] email skipped (no smtp): route={} event={}", route.getId(), eventType);
            return;
        }
        try {
            MimeMessage message = sender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, false, "UTF-8");
            if (!mailFrom.isBlank()) {
                helper.setFrom(mailFrom);
            }
            helper.setTo(email.split(","));
            helper.setSubject("[Canary 回滚][" + eventType + "] route " + route.getId());
            helper.setText("route=" + route.getId() + "\nname=" + route.getName()
                    + "\nevent=" + eventType + "\nweight=" + route.getCanaryWeight()
                    + "\nstatus=" + route.getStatus() + "\nreason=" + reason, false);
            sender.send(message);
            log.info("[ROUTE ALERT] email sent route={} event={} to={}", route.getId(), eventType, email);
        } catch (Exception ex) {
            log.warn("[ROUTE ALERT] email failed route={} error={}", route.getId(), ex.getMessage());
        }
    }

    private void post(ObjectNode body) {
        String payload = body.toString();
        String signature = sign(payload);
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                var request = client.post().uri(webhook).contentType(MediaType.APPLICATION_JSON);
                if (!signature.isBlank()) {
                    request.header("X-MaaS-Signature", signature);
                }
                request.body(payload).retrieve().toBodilessEntity();
                log.info("[ROUTE ALERT] webhook sent attempt={}", attempt);
                return;
            } catch (Exception ex) {
                log.warn("[ROUTE ALERT] webhook failed attempt={}/{} error={}",
                        attempt, maxAttempts, ex.getMessage());
                if (attempt == maxAttempts) {
                    return;
                }
                try {
                    Thread.sleep(retryBackoffMs * attempt);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
    }

    /** 生成 HMAC-SHA256 签名；未配置 secret 时返回空串。 */
    private String sign(String payload) {
        if (webhookSecret.isBlank()) {
            return "";
        }
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(webhookSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return "sha256=" + HexFormat.of().formatHex(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception ex) {
            log.warn("[ROUTE ALERT] webhook sign failed error={}", ex.getMessage());
            return "";
        }
    }

    /** 应用关闭时停止告警线程。 */
    @PreDestroy
    public void shutdown() {
        executor.shutdownNow();
    }
}
