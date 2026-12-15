/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.scheduler.app.service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

/**
 * GPU 告警通知：按渠道发送——webhook(通用 JSON) / wecom(企业微信群机器人) / email(SMTP)。
 *
 * <p>自定义 target 优先，其次全局默认（webhook 与 wecom 默认）。邮件依赖 SMTP 配置；未配置则跳过。</p>
 */
@Component
public class GpuAlertNotifier {

    private static final Logger log = LoggerFactory.getLogger(GpuAlertNotifier.class);

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final ObjectProvider<JavaMailSender> mailSender;
    private final String defaultWebhook;
    private final String defaultWecom;
    private final String mailFrom;
    private final String smtpHost;

    public GpuAlertNotifier(ObjectProvider<JavaMailSender> mailSender,
                            @Value("${maas.gpu.alert.webhook:}") String defaultWebhook,
                            @Value("${maas.gpu.alert.wecom:}") String defaultWecom,
                            @Value("${maas.gpu.alert.mail-from:${MAAS_ALERT_MAIL_FROM:}}") String mailFrom,
                            @Value("${MAAS_ALERT_SMTP_HOST:}") String smtpHost) {
        this.mailSender = mailSender;
        this.defaultWebhook = defaultWebhook;
        this.defaultWecom = defaultWecom;
        this.mailFrom = mailFrom;
        this.smtpHost = smtpHost;
        log.info("[GPU ALERT] notifier init smtpHostSet={} mailSenderAvailable={}",
                smtpHost != null && !smtpHost.isBlank(), mailSender.getIfAvailable() != null);
    }

    /**
     * 发送通知。
     *
     * @param channel  渠道：webhook/wecom/email（空按 webhook）
     * @param target   目标（URL 或邮箱列表）；空则用默认 webhook
     * @param severity 级别
     * @param status   firing/resolved
     * @param message  文本
     */
    public void notify(String channel, String target, String severity, String status, String message) {
        String ch = (channel == null || channel.isBlank()) ? "webhook" : channel;
        switch (ch) {
            case "wecom" -> sendWecom(target, message);
            case "email" -> sendEmail(target, severity, status, message);
            default -> sendWebhook(target == null || target.isBlank() ? defaultWebhook : target, severity, status, message);
        }
    }

    /**
     * 发送结构化告警；邮件使用 HTML + 纯文本，IM/Webhook 使用短消息。
     *
     * @param channel 渠道
     * @param target  目标
     * @param context 告警上下文
     */
    public void notifyAlert(String channel, String target, GpuAlertContext context) {
        String ch = (channel == null || channel.isBlank()) ? "webhook" : channel;
        switch (ch) {
            case "email" -> sendAlertEmail(target, context);
            case "wecom" -> sendWecom(target, GpuAlertEmailRenderer.shortMessage(context));
            default -> sendWebhook(target == null || target.isBlank() ? defaultWebhook : target,
                    context.severity(), context.status(),
                    GpuAlertEmailRenderer.shortMessage(context));
        }
    }

    private void sendWebhook(String url, String severity, String status, String message) {
        if (url == null || url.isBlank()) {
            return;
        }
        String body = "{\"severity\":\"" + safe(severity) + "\",\"status\":\"" + safe(status)
                + "\",\"message\":\"" + safe(message) + "\"}";
        post(url, body);
    }

    private void sendWecom(String url, String message) {
        String dest = (url == null || url.isBlank()) ? defaultWecom : url;
        if (dest == null || dest.isBlank()) {
            return;
        }
        post(dest, "{\"msgtype\":\"text\",\"text\":{\"content\":\"" + safe(message) + "\"}}");
    }

    /**
     * 发送审计摘要；邮件使用 HTML + 纯文本，其他渠道使用文本摘要。
     *
     * @param channel 渠道
     * @param target  目标
     * @param subject 邮件主题
     * @param text    纯文本正文
     * @param html    HTML 正文
     */
    public void notifyAudit(String channel, String target, String subject,
                            String text, String html) {
        String ch = (channel == null || channel.isBlank()) ? "webhook" : channel;
        switch (ch) {
            case "email" -> sendHtmlEmail(target, subject, text, html);
            case "wecom" -> sendWecom(target, text);
            default -> sendWebhook(target == null || target.isBlank() ? defaultWebhook : target,
                    "info", "report", text);
        }
    }

    /** 结构化告警邮件（HTML + 纯文本）。 */
    private void sendAlertEmail(String target, GpuAlertContext context) {
        sendHtmlEmail(target, GpuAlertEmailRenderer.subject(context),
                GpuAlertEmailRenderer.text(context), GpuAlertEmailRenderer.html(context));
    }

    /** 发送 HTML + 纯文本邮件。 */
    private void sendHtmlEmail(String target, String subject, String text, String html) {
        JavaMailSender sender = mailSender.getIfAvailable();
        if (sender == null || smtpHost == null || smtpHost.isBlank() || target == null || target.isBlank()) {
            log.warn("[GPU ALERT] email skipped (no smtp or target): {}", subject);
            return;
        }
        try {
            MimeMessage message = sender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
            if (mailFrom != null && !mailFrom.isBlank()) {
                helper.setFrom(mailFrom);
            }
            helper.setTo(target.split(","));
            helper.setSubject(subject);
            helper.setText(text, html);
            message.setHeader("Auto-Submitted", "auto-generated");
            sender.send(message);
            log.info("[GPU ALERT] email sent subject={}", subject);
        } catch (Exception ex) {  // noqa: BLE001
            log.warn("[GPU ALERT] email notify failed subject={}: {}", subject, ex.getMessage());
        }
    }

    private void sendEmail(String target, String severity, String status, String message) {
        JavaMailSender sender = mailSender.getIfAvailable();
        if (sender == null || smtpHost == null || smtpHost.isBlank() || target == null || target.isBlank()) {
            log.warn("[GPU ALERT] email skipped (no smtp or target): {}", message);
            return;
        }
        try {
            SimpleMailMessage mail = new SimpleMailMessage();
            if (mailFrom != null && !mailFrom.isBlank()) {
                mail.setFrom(mailFrom);
            }
            mail.setTo(target.split(","));
            mail.setSubject("[GPU 告警][" + severity + "] " + status);
            mail.setText(message);
            sender.send(mail);
        } catch (Exception ex) {  // noqa: BLE001
            log.warn("[GPU ALERT] email notify failed: {}", ex.getMessage());
        }
    }

    private void post(String url, String body) {
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(5))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build();
            http.send(req, HttpResponse.BodyHandlers.discarding());
        } catch (Exception ex) {  // noqa: BLE001
            log.warn("[GPU ALERT] notify failed {}: {}", url, ex.getMessage());
        }
    }

    private static String safe(String v) {
        return v == null ? "" : v.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
