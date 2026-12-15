/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.serving.domain.entity.InferenceRoute;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.javamail.JavaMailSender;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Canary webhook：签名、重试与 payload 测试。 */
class InferenceRouteAlertNotifierTest {

    private HttpServer server;
    private InferenceRouteAlertNotifier notifier;

    @AfterEach
    void tearDown() {
        if (notifier != null) {
            notifier.shutdown();
        }
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void retriesAndSignsWebhookPayload() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        AtomicReference<String> body = new AtomicReference<>();
        AtomicReference<String> signature = new AtomicReference<>();
        CountDownLatch done = new CountDownLatch(1);
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/hook", exchange -> {
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            signature.set(exchange.getRequestHeaders().getFirst("X-MaaS-Signature"));
            int attempt = calls.incrementAndGet();
            exchange.sendResponseHeaders(attempt < 3 ? 500 : 200, -1);
            exchange.close();
            if (attempt >= 3) {
                done.countDown();
            }
        });
        server.start();

        @SuppressWarnings("unchecked")
        ObjectProvider<JavaMailSender> mail = mock(ObjectProvider.class);
        when(mail.getIfAvailable()).thenReturn(null);
        String webhook = "http://127.0.0.1:" + server.getAddress().getPort() + "/hook";
        notifier = new InferenceRouteAlertNotifier(new ObjectMapper(), mail, webhook, "",
                "", "", 1000, "s3cr3t", 3, 1);

        notifier.rollback(route(), "auto_rollback", "error_rate", "{\"errorRate\":0.2}");

        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertEquals(3, calls.get());
        JsonNode payload = new ObjectMapper().readTree(body.get());
        assertEquals("canary_rollback", payload.path("type").asText());
        assertEquals("auto_rollback", payload.path("event").asText());
        assertEquals(7L, payload.path("routeId").asLong());
        assertEquals(expectedSignature(body.get(), "s3cr3t"), signature.get());
    }

    private static InferenceRoute route() {
        InferenceRoute route = new InferenceRoute();
        route.setId(7L);
        route.setTenantId(0L);
        route.setName("smoke");
        route.setCanaryWeight(10);
        route.setStatus("canary");
        route.setGatePolicyJson("{}");
        return route;
    }

    private static String expectedSignature(String payload, String secret) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return "sha256=" + HexFormat.of().formatHex(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
    }
}
