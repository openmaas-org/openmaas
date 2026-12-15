/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.image.domain.repository.BaseImageRepository;
import com.maas.image.domain.repository.ImageProfileRepository;
import com.maas.image.domain.vo.BaseImage;
import com.maas.image.domain.vo.ImageComponent;
import com.maas.image.domain.vo.ImageLayer;
import com.maas.image.domain.vo.ImageProfile;
import com.maas.image.infrastructure.persistence.DbBaseImageCatalog;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.Map;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** image-service 集成测试：规约校验/CRUD + 构建任务 + 事件摄入。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "maas.image.catalog.strict=false")
@AutoConfigureMockMvc
@Testcontainers
class ImageServiceIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:15")
            .withDatabaseName("maas_image").withUsername("maas").withPassword("maas");

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> POSTGRES.getJdbcUrl()
                + (POSTGRES.getJdbcUrl().contains("?") ? "&" : "?") + "currentSchema=image&stringtype=unspecified");
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    private static final String TENANT = "0";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private ImageProfileRepository profileRepository;

    @Autowired
    private BaseImageRepository baseImageRepository;

    @Autowired
    private DbBaseImageCatalog baseImageCatalog;

    private String validSpec() throws Exception {
        return objectMapper.writeValueAsString(Map.of(
                "apiVersion", "image.maas.io/v1",
                "kind", "ImageSpec",
                "metadata", Map.of("name", "llm-train-rocm", "description", "test"),
                "spec", Map.of(
                        "baseImage", "public/base/hardware/rocm:ubuntu24.04",
                        "platforms", java.util.List.of("linux/amd64"),
                        "vendor", "amd",
                        "accelerator", "rocm",
                        "build", Map.of("mode", "structured",
                                "systemPackages", java.util.List.of("curl", "tzdata"),
                                "python", Map.of("version", "3.12"),
                                "pip", java.util.List.of(Map.of("name", "torch", "version", "2.4.0")),
                                "entrypoint", java.util.List.of("python", "-m", "train")),
                        "resources", Map.of("cpu", 4, "memoryMib", 8192, "timeoutSeconds", 3600),
                        "license", "MIT",
                        "source", "self-built")));
    }

    private String body(String specJson) throws Exception {
        return objectMapper.writeValueAsString(Map.of("specJson", specJson));
    }

    @Test
    @DisplayName("规约校验：合法通过、非法名称失败")
    void validateSpec() throws Exception {
        mockMvc.perform(post("/api/v1/images/specs/validate").header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON).content(body(validSpec())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.valid").value(true));
        String bad = validSpec().replace("llm-train-rocm", "Bad_Name");
        mockMvc.perform(post("/api/v1/images/specs/validate").header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON).content(body(bad)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.valid").value(false));
    }

    @Test
    @DisplayName("规约 CRUD")
    void specCrud() throws Exception {
        MvcResult r = mockMvc.perform(post("/api/v1/images/specs").header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON).content(body(validSpec())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("llm-train-rocm"))
                .andReturn();
        long id = objectMapper.readTree(r.getResponse().getContentAsString()).path("data").path("id").asLong();
        mockMvc.perform(get("/api/v1/images/specs/{id}", id).header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.id").value(String.valueOf(id)));
        mockMvc.perform(get("/api/v1/images/specs").header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(1));
    }

    @Test
    @DisplayName("构建任务：创建/取消/事件摄入成功")
    void buildLifecycle() throws Exception {
        MvcResult r = mockMvc.perform(post("/api/v1/images/builds").header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("specJson", validSpec()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("pending"))
                .andReturn();
        long id = objectMapper.readTree(r.getResponse().getContentAsString()).path("data").path("id").asLong();

        // 事件：progress → running
        mockMvc.perform(post("/internal/images/builds/{id}/events", id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"progress\",\"ts\":\"2026-10-02T12:00:00Z\",\"phase\":\"build\",\"percent\":40}"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/images/builds/{id}", id).header("X-Tenant-Id", TENANT))
                .andExpect(jsonPath("$.data.status").value("running"))
                .andExpect(jsonPath("$.data.progress").value(40));

        // 事件：result succeeded → 产物
        mockMvc.perform(post("/internal/images/builds/{id}/events", id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"result\",\"ts\":\"2026-10-02T12:01:00Z\",\"status\":\"succeeded\","
                                + "\"image\":{\"repository\":\"private/t/app\",\"digest\":\"sha256:" + "a".repeat(64)
                                + "\",\"sizeBytes\":123,"
                                + "\"sbom\":{\"bomFormat\":\"CycloneDX\",\"components\":[{\"name\":\"a\"},{\"name\":\"b\"}]},"
                                + "\"scan\":{\"Results\":[{\"Vulnerabilities\":[{\"Severity\":\"CRITICAL\"},{\"Severity\":\"HIGH\"},{\"Severity\":\"HIGH\"}]}]},"
                                + "\"signature\":\"private/t/app@sha256:" + "a".repeat(64) + "\"}}"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/images/builds/{id}", id).header("X-Tenant-Id", TENANT))
                .andExpect(jsonPath("$.data.status").value("succeeded"));
        MvcResult list = mockMvc.perform(get("/api/v1/images/artifacts").header("X-Tenant-Id", TENANT))
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.records[0].signed").value(true))
                .andExpect(jsonPath("$.data.records[0].hasSbom").value(true))
                .andExpect(jsonPath("$.data.records[0].componentCount").value(2))
                .andExpect(jsonPath("$.data.records[0].critical").value(1))
                .andExpect(jsonPath("$.data.records[0].high").value(2))
                .andReturn();
        long artifactId = objectMapper.readTree(list.getResponse().getContentAsString())
                .path("data").path("records").get(0).path("id").asLong();
        mockMvc.perform(get("/api/v1/images/artifacts/{id}", artifactId).header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sbomJson").value(org.hamcrest.Matchers.containsString("CycloneDX")))
                .andExpect(jsonPath("$.data.scanJson").value(org.hamcrest.Matchers.containsString("CRITICAL")))
                .andExpect(jsonPath("$.data.signature").value("private/t/app@sha256:" + "a".repeat(64)));
    }

    @Test
    @DisplayName("结构档案：分层/构件持久化与读取")
    void profileRoundtrip() {
        long subjectId = System.nanoTime();
        ImageProfile saved = profileRepository.save(new ImageProfile(null, 0L, "artifact", subjectId,
                "reg/maas/demo", "sha256:" + "b".repeat(64), "application/vnd.oci.image.manifest.v1+json",
                "linux", "amd64", null, 1024L, 2, "{\"Env\":[\"A=1\"]}", null, null,
                "structural", "trivy", "0.50.0", null, null, null));
        profileRepository.replaceLayers(saved.id(), java.util.List.of(
                new ImageLayer(null, saved.id(), 0, "sha256:l0", 100L, "application/vnd.oci.image.layer.v1.tar+gzip",
                        "/bin/sh -c #(nop) ADD file", false),
                new ImageLayer(null, saved.id(), 1, "sha256:l1", 200L, "application/vnd.oci.image.layer.v1.tar+gzip",
                        "RUN echo hi", false)));
        profileRepository.replaceComponents(saved.id(), java.util.List.of(
                new ImageComponent(null, saved.id(), "openssl", "3.0.1", "library", "Apache-2.0", "pkg:deb/openssl@3.0.1", "deb", "deb", "os"),
                new ImageComponent(null, saved.id(), "bash", "5.2", "application", "GPL", null, "os", "other", "application")));

        ImageProfile loaded = profileRepository.findBySubject("artifact", subjectId).orElseThrow();
        org.junit.jupiter.api.Assertions.assertEquals(2, loaded.layerCount());
        org.junit.jupiter.api.Assertions.assertEquals(2, profileRepository.findLayers(saved.id()).size());
        org.junit.jupiter.api.Assertions.assertEquals(2L, profileRepository.countComponents(saved.id(), null));
        org.junit.jupiter.api.Assertions.assertEquals(1L, profileRepository.countComponents(saved.id(), "openssl"));
        org.junit.jupiter.api.Assertions.assertEquals(1, profileRepository.findComponents(saved.id(), "bash", 0, 10).size());
    }

    @Test
    @DisplayName("基础镜像：DB 持久化并进入目录")
    void baseImageRepositoryRoundtrip() {
        String name = "public/test:detail-" + System.nanoTime();
        baseImageRepository.save(new BaseImage(null, name, "sha256:" + "c".repeat(64), "public/test", "detail",
                "docker.io/public/test:detail@sha256:" + "c".repeat(64), null, 2048L, "desc", null,
                "mirror", "MIT", "2026-10-02", null, "amd", "rocm", "registered", null, null, null,
                false, "registered", 0L, 0L, null, null, null, false, null, null, null, false));
        org.junit.jupiter.api.Assertions.assertTrue(baseImageRepository.findByName(name).isPresent());
        org.junit.jupiter.api.Assertions.assertTrue(baseImageCatalog.findByName(name).isPresent());
    }
}

