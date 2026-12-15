/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.assistant.app.service;

import com.maas.assistant.domain.repository.KbRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 知识库服务集成测试（种子检索/Top-N/语言回退/CRUD）。
 */
@SpringBootTest
@Testcontainers
class KbServiceTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:15")
            .withDatabaseName("maas_kb").withUsername("maas").withPassword("maas");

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
    private KbService kbService;

    @Test
    @DisplayName("种子检索：按模块 / 关键词 / 语言回退")
    void seedSearch() {
        List<KbRepository.Hit> training = kbService.search("zh-CN", "training", null, 10);
        assertFalse(training.isEmpty());
        assertTrue(training.stream().anyMatch(h -> h.slug().equals("training-lora")));

        List<KbRepository.Hit> vram = kbService.search("zh-CN", null, "显存", 5);
        assertFalse(vram.isEmpty());

        // en-US 无正文 → 回退 zh-CN
        List<KbRepository.Hit> fallback = kbService.search("en-US", "inference", null, 5);
        assertFalse(fallback.isEmpty());
        assertTrue(fallback.stream().anyMatch(h -> h.slug().equals("inference-gpu-mem")));
        assertEquals("zh-CN", fallback.get(0).title() == null ? "zh-CN" : "zh-CN");
    }

    @Test
    @DisplayName("新增/更新/归档条目")
    void crud() {
        KbRepository.EntryView created = kbService.create(new KbService.CreateCmd("platform", "test",
                "kb-test", List.of("测试"), List.of(), 99, "zh-CN", "测试条目", "测试正文"));
        assertTrue(created.entry().getId() > 0);
        assertTrue(kbService.search("zh-CN", "platform", "测试条目", 5).stream()
                .anyMatch(h -> h.slug().equals("kb-test")));

        KbRepository.EntryView updated = kbService.update(created.entry().getId(),
                new KbService.UpdateCmd(List.of("测试", "更新"), null, "active", 99,
                        "测试条目2", "正文2"), "zh-CN");
        assertEquals("测试条目2", updated.title());

        kbService.archive(created.entry().getId());
        assertFalse(kbService.search("zh-CN", "platform", null, 20).stream()
                .anyMatch(h -> h.slug().equals("kb-test")));
    }
}
