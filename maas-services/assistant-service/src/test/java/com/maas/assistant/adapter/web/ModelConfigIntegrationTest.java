/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.assistant.adapter.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 智伴模型配置集成测试：加密存取、掩码、系统默认与租户覆盖。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@Testcontainers
class ModelConfigIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:15")
            .withDatabaseName("maas_assistant").withUsername("maas").withPassword("maas");

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry registry) {
        String url = POSTGRES.getJdbcUrl();
        registry.add("spring.datasource.url", () ->
                url.contains("?") ? url + "&stringtype=unspecified&currentSchema=assistant"
                        : url + "?stringtype=unspecified&currentSchema=assistant");
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("maas.assistant.secret", () -> "test-secret");
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    @DisplayName("系统默认保存 + 租户覆盖 + 密文落库 + 掩码返回")
    void systemDefaultAndTenantOverride() throws Exception {
        // 1) 系统级（tenant=0）保存
        mockMvc.perform(put("/api/v1/assistant/model-config")
                        .header("X-Tenant-Id", "0")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json("sk-system-123456", "deepseek-chat")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.source").value("tenant"))
                .andExpect(jsonPath("$.data.hasApiKey").value(true))
                .andExpect(jsonPath("$.data.secretConfigured").value(true))
                .andExpect(jsonPath("$.data.apiKeyMasked").value("sk-s****3456"))
                .andExpect(jsonPath("$.data.model").value("deepseek-chat"));

        // 密文落库（非明文）
        String cipher = jdbc.queryForObject(
                "SELECT api_key_cipher FROM model_config WHERE tenant_id=0", String.class);
        assertNotEquals("sk-system-123456", cipher);

        // 2) 其它租户读取 → 命中系统默认
        mockMvc.perform(get("/api/v1/assistant/model-config").header("X-Tenant-Id", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.source").value("system"))
                .andExpect(jsonPath("$.data.apiKeyMasked").value("sk-s****3456"));

        // 3) 租户级覆盖保存
        mockMvc.perform(put("/api/v1/assistant/model-config")
                        .header("X-Tenant-Id", "5")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json("sk-tenant-abcdef", "tenant-model")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.source").value("tenant"))
                .andExpect(jsonPath("$.data.model").value("tenant-model"));

        // 4) 租户读取 → 覆盖生效
        mockMvc.perform(get("/api/v1/assistant/model-config").header("X-Tenant-Id", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.source").value("tenant"))
                .andExpect(jsonPath("$.data.model").value("tenant-model"));

        // 5) 系统级仍保持系统默认（不受租户覆盖影响）
        mockMvc.perform(get("/api/v1/assistant/model-config").header("X-Tenant-Id", "0"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.model").value("deepseek-chat"));
    }

    private String json(String apiKey, String model) throws Exception {
        return objectMapper.writeValueAsString(Map.of(
                "baseUrl", "https://api.deepseek.com/v1",
                "apiKey", apiKey,
                "model", model,
                "temperature", 0.7,
                "maxTokens", 2048));
    }
}
