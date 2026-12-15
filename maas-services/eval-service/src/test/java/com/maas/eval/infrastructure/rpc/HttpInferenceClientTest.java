package com.maas.eval.infrastructure.rpc;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HttpInferenceClientTest {

    @Test
    void sendsPromptWithContentLength() throws Exception {
        AtomicReference<String> body = new AtomicReference<>();
        AtomicReference<String> contentLength = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress(0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            contentLength.set(exchange.getRequestHeaders().getFirst("Content-Length"));
            byte[] response = "{\"choices\":[{\"message\":{\"content\":\"2\"}}]}"
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        server.start();
        try {
            String endpoint = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1";
            String actual = new HttpInferenceClient(new ObjectMapper(), 5)
                    .complete(endpoint, "1+1=? reply only number");
            assertEquals("2", actual);
            assertNotNull(contentLength.get());
            assertTrue(body.get().contains("1+1=? reply only number"));
        } finally {
            server.stop(0);
        }
    }
}
