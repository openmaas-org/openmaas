package com.maas.dataset.adapter.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.dataset.domain.port.DatasetFileStorage;
import com.maas.dataset.domain.vo.StoredObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 数据集管理的 Controller 集成测试。
 *
 * <p>分层：adapter/web。真实 PostgreSQL（Testcontainers）+ Flyway，经 MockMvc 走完整链路；
 * 文件存储用内存假实现替代 MinIO；每功能 1 Happy + 1 Bad，事务回滚隔离。</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@Transactional
@Testcontainers
@Import(DatasetControllerIntegrationTest.FakeStorageConfig.class)
class DatasetControllerIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:15")
            .withDatabaseName("maas_dataset")
            .withUsername("maas")
            .withPassword("maas");

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", DatasetControllerIntegrationTest::jdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        // 校验走同步路径：集成测试在未提交事务内运行，异步任务无法看到未提交数据
        registry.add("maas.dataset.validate.async", () -> "false");
    }

    private static String jdbcUrl() {
        String url = POSTGRES.getJdbcUrl();
        return url.contains("?") ? url + "&stringtype=unspecified&currentSchema=dataset" : url + "?stringtype=unspecified&currentSchema=dataset";
    }

    private static final String TENANT = "0";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    @DisplayName("注册并查询数据集（Happy）")
    void registerAndQuery() throws Exception {
        long id = createDataset(assetName("calibration", "it-ds"));
        mockMvc.perform(get("/api/v1/datasets/{id}", id).header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.status").value("created"))
                .andExpect(jsonPath("$.data.taskType").value("sft"))
                .andExpect(jsonPath("$.data.purpose").value("calibration"))
                .andExpect(jsonPath("$.data.leakageGroup").value("it-group"))
                .andExpect(jsonPath("$.data.format").value("jsonl"))
                .andExpect(jsonPath("$.data.version").value(1));
    }

    @Test
    @DisplayName("冻结金标数据集（Happy）")
    void freezeGoldenDataset() throws Exception {
        long id = createDatasetWithPurpose(assetName("golden", "it-ds-freeze"), "golden");
        mockMvc.perform(post("/api/v1/datasets/{id}/freeze", id).header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.frozenAt").isNotEmpty());
    }

    @Test
    @DisplayName("撤回已发布版本（Happy）")
    void withdrawReleasedDataset() throws Exception {
        long id = createAndUploadJsonl(assetName("calibration", "it-ds-withdraw"),
                "{\"a\":1}\n");
        mockMvc.perform(post("/api/v1/datasets/{id}/release", id).header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/datasets/{id}/withdraw", id)
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"license issue\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.releaseStatus").value("withdrawn"))
                .andExpect(jsonPath("$.data.withdrawnReason").value("license issue"))
                .andExpect(jsonPath("$.data.withdrawnAt").isNotEmpty());
        mockMvc.perform(post("/api/v1/datasets/{id}/restore", id).header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.releaseStatus").value("released"))
                .andExpect(jsonPath("$.data.releasedAt").isNotEmpty());
    }

    @Test
    @DisplayName("冻结校准数据集（Bad）")
    void freezeCalibrationDatasetRejected() throws Exception {
        long id = createDataset(assetName("calibration", "it-ds-freeze-bad"));
        mockMvc.perform(post("/api/v1/datasets/{id}/freeze", id).header("X-Tenant-Id", TENANT))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40000));
    }

    @Test
    @DisplayName("重复注册同名同版本数据集（Bad）")
    void duplicateRegister() throws Exception {
        String name = assetName("calibration", "it-ds-dup");
        createDataset(name);
        mockMvc.perform(post("/api/v1/datasets")
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(name)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(40904));
    }

    @Test
    @DisplayName("上传合法 JSONL 并校验通过（Happy）")
    void uploadValidJsonl() throws Exception {
        long id = createDataset(assetName("calibration", "it-ds-up"));
        String content = "{\"instruction\":\"a\",\"output\":\"1\"}\n"
                + "{\"instruction\":\"b\",\"output\":\"2\"}\n"
                + "{\"instruction\":\"c\",\"output\":\"3\"}\n";
        MockMultipartFile file = new MockMultipartFile(
                "file", "data.jsonl", "application/json", content.getBytes(StandardCharsets.UTF_8));
        mockMvc.perform(multipart("/api/v1/datasets/{id}/upload", id)
                        .file(file).header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.status").value("available"))
                .andExpect(jsonPath("$.data.rowCount").value(3))
                .andExpect(jsonPath("$.data.storageUri").value(org.hamcrest.Matchers.startsWith("s3://")))
                .andExpect(jsonPath("$.data.checksum").isNotEmpty());
    }

    @Test
    @DisplayName("上传非法 JSONL 标记为 invalid（Bad）")
    void uploadInvalidJsonl() throws Exception {
        long id = createDataset(assetName("calibration", "it-ds-bad"));
        String content = "{\"a\":1}\nnot-a-json\n";
        MockMultipartFile file = new MockMultipartFile(
                "file", "bad.jsonl", "application/json", content.getBytes(StandardCharsets.UTF_8));
        mockMvc.perform(multipart("/api/v1/datasets/{id}/upload", id)
                        .file(file).header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("invalid"));
    }

    @Test
    @DisplayName("创建下一版本并查询版本列表（Happy）")
    void versionManagement() throws Exception {
        String name = assetName("calibration", "it-ds-ver");
        long v1 = createDataset(name);
        mockMvc.perform(post("/api/v1/datasets/{id}/versions", v1)
                        .header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.version").value(2))
                .andExpect(jsonPath("$.data.isLatest").value(true));

        mockMvc.perform(get("/api/v1/datasets/versions").param("name", name)
                        .header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].version").value(2))
                .andExpect(jsonPath("$.data[0].isLatest").value(true))
                .andExpect(jsonPath("$.data[1].version").value(1))
                .andExpect(jsonPath("$.data[1].isLatest").value(false));

        mockMvc.perform(get("/api/v1/datasets/latest").param("name", name)
                        .header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.version").value(2));

        mockMvc.perform(get("/api/v1/datasets")
                        .param("keyword", name).param("latestOnly", "true")
                        .header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.records[0].version").value(2))
                .andExpect(jsonPath("$.data.records[0].isLatest").value(true));
    }

    @Test
    @DisplayName("对不存在的数据集创建版本（Bad）")
    void createNextVersionMissing() throws Exception {
        mockMvc.perform(post("/api/v1/datasets/{id}/versions", 999999999L)
                        .header("X-Tenant-Id", TENANT))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(40400));
    }

    @Test
    @DisplayName("预览已上传的 JSONL（Happy）")
    void previewJsonl() throws Exception {
        long id = createAndUploadJsonl(assetName("calibration", "it-ds-prev"),
                "{\"instruction\":\"a\",\"output\":\"1\"}\n"
                        + "{\"instruction\":\"b\",\"output\":\"2\"}\n"
                        + "{\"instruction\":\"c\",\"output\":\"3\"}\n");
        mockMvc.perform(get("/api/v1/datasets/{id}/preview", id).param("limit", "2")
                        .header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.format").value("jsonl"))
                .andExpect(jsonPath("$.data.columns[0]").value("instruction"))
                .andExpect(jsonPath("$.data.rows.length()").value(2))
                .andExpect(jsonPath("$.data.truncated").value(true));
    }

    @Test
    @DisplayName("预览未上传的数据集（Bad）")
    void previewWithoutUpload() throws Exception {
        long id = createDataset(assetName("calibration", "it-ds-prev-bad"));
        mockMvc.perform(get("/api/v1/datasets/{id}/preview", id).header("X-Tenant-Id", TENANT))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40000));
    }

    /** 注册数据集并返回 ID。 */
    @Test
    @DisplayName("触发导入无在线节点保持 pending（Happy）")
    void triggerImportStaysPending() throws Exception {
        long id = createDataset(assetName("calibration", "it-import"));
        String body = "{\"source\":\"hf\",\"repoId\":\"tatsu-lab/alpaca\"}";
        MvcResult result = mockMvc.perform(post("/api/v1/datasets/{id}/import", id)
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.status").value("pending"))
                .andReturn();
        long taskId = objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data").path("taskId").asLong();
        mockMvc.perform(get("/api/v1/dataset-imports/{taskId}", taskId).header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("pending"));
        mockMvc.perform(get("/api/v1/datasets/{id}/imports", id).header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1));
    }

    private static String assetName(String role, String label) {
        return "public-" + role + "-" + label + "-" + UUID.randomUUID() + "-en";
    }

    private long createDataset(String name) throws Exception {
        return createDatasetWithPurpose(name, "calibration");
    }

    private long createDatasetWithPurpose(String name, String purpose) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/datasets")
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(name, purpose)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andReturn();
        JsonNode node = objectMapper.readTree(result.getResponse().getContentAsString());
        return node.path("data").path("id").asLong();
    }

    /** 注册并上传 JSONL，返回数据集 ID。 */
    private long createAndUploadJsonl(String name, String content) throws Exception {
        long id = createDataset(name);
        MockMultipartFile file = new MockMultipartFile(
                "file", "data.jsonl", "application/json", content.getBytes(StandardCharsets.UTF_8));
        mockMvc.perform(multipart("/api/v1/datasets/{id}/upload", id)
                        .file(file).header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("available"));
        return id;
    }

    /** 构造注册请求体。 */
    private String body(String name) throws Exception {
        return body(name, "calibration");
    }

    private String body(String name, String purpose) throws Exception {
        return objectMapper.writeValueAsString(Map.of(
                "name", name, "taskType", "sft", "modality", "text",
                "format", "jsonl", "origin", "upload",
                "purpose", purpose, "leakageGroup", "it-group"));
    }

    /** 内存版存储假实现，避免集成测试依赖 MinIO。 */
    @TestConfiguration
    static class FakeStorageConfig {
        @Bean
        @Primary
        DatasetFileStorage fakeDatasetFileStorage() {
            return new InMemoryStorage();
        }
    }

    /** 简单内存存储：记录字节并按 uri 读回。 */
    static class InMemoryStorage implements DatasetFileStorage {
        private static final String PREFIX = "s3://test-bucket/";
        private final Map<String, byte[]> store = new ConcurrentHashMap<>();

        @Override
        public StoredObject store(String objectKey, InputStream data, long size, String contentType) {
            try {
                byte[] bytes = data.readAllBytes();
                store.put(PREFIX + objectKey, bytes);
                return new StoredObject(PREFIX + objectKey, sha256(bytes), bytes.length);
            } catch (IOException ex) {
                throw new UncheckedIOException(ex);
            }
        }

        @Override
        public InputStream openByUri(String uri) {
            return new ByteArrayInputStream(store.get(uri));
        }

        private String sha256(byte[] bytes) {
            try {
                return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
            } catch (NoSuchAlgorithmException ex) {
                throw new IllegalStateException(ex);
            }
        }
    }
}
