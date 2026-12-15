/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.assistant.app.service;

import com.maas.assistant.domain.entity.Conversation;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.tenant.TenantContext;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 租户隔离测试：跨租户不可读会话/消息。
 */
@SpringBootTest
@Testcontainers
class ConversationIsolationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:15")
            .withDatabaseName("maas_isolation").withUsername("maas").withPassword("maas");

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry registry) {
        String url = POSTGRES.getJdbcUrl();
        registry.add("spring.datasource.url", () ->
                url.contains("?") ? url + "&stringtype=unspecified&currentSchema=assistant"
                        : url + "?stringtype=unspecified&currentSchema=assistant");
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired
    private ConversationService conversationService;

    @Test
    @DisplayName("租户 A 的会话对租户 B 不可见")
    void crossTenantInvisible() {
        try {
            TenantContext.set(1L);
            Conversation a = conversationService.create("tenant-a", null);
            assertEquals(1, conversationService.list(null, null, null, 1, 10).total());

            TenantContext.set(2L);
            assertThrows(BizException.class,
                    () -> conversationService.messages(a.getId(), null, 10));
            assertEquals(0, conversationService.list(null, null, null, 1, 10).total());

            conversationService.create("tenant-b", null);
            assertEquals(1, conversationService.list(null, null, null, 1, 10).total());

            TenantContext.set(1L);
            assertEquals(1, conversationService.list(null, null, null, 1, 10).total());
        } finally {
            TenantContext.clear();
        }
    }
}
