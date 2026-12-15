package com.maas.artifact.adapter.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.audit.AuditUser;
import com.maas.artifact.app.service.ArtifactCleanupService;
import com.maas.common.minio.MinioTemplate;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.jdbc.core.JdbcTemplate;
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
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 制品管理 Controller 集成测试。
 *
 * <p>分层：adapter/web。真实 PostgreSQL（Testcontainers）+ Flyway。</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@Transactional
@Testcontainers
class ArtifactControllerIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:15")
            .withDatabaseName("maas_artifact")
            .withUsername("maas")
            .withPassword("maas");

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", ArtifactControllerIntegrationTest::jdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    private static String jdbcUrl() {
        String url = POSTGRES.getJdbcUrl();
        return url.contains("?") ? url + "&stringtype=unspecified&currentSchema=artifact" : url + "?stringtype=unspecified&currentSchema=artifact";
    }

    private static final String TENANT = "0";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ArtifactCleanupService cleanupService;

    @MockBean
    private MinioTemplate minioTemplate;

    @BeforeEach
    void ensureReferenceSchemas() {
        when(minioTemplate.listObjects(anyString(), anyString())).thenReturn(java.util.List.of());
        jdbcTemplate.execute("CREATE SCHEMA IF NOT EXISTS compress");
        jdbcTemplate.execute("CREATE SCHEMA IF NOT EXISTS serving");
        jdbcTemplate.execute("CREATE SCHEMA IF NOT EXISTS eval");
        jdbcTemplate.execute("CREATE SCHEMA IF NOT EXISTS training");
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS compress.compression_job (
                  id BIGINT PRIMARY KEY, source_model_id BIGINT, source_artifact_id BIGINT,
                  output_artifact_id BIGINT, method VARCHAR(16), target_quant VARCHAR(16),
                  calibration_dataset_id BIGINT, created_at TIMESTAMPTZ DEFAULT now())
                """);
        jdbcTemplate.execute("CREATE TABLE IF NOT EXISTS compress.compression_plan (id BIGINT PRIMARY KEY, inputs_json JSONB)");
        jdbcTemplate.execute("CREATE TABLE IF NOT EXISTS serving.inference_instance (id BIGINT PRIMARY KEY, artifact_id BIGINT)");
        jdbcTemplate.execute("CREATE TABLE IF NOT EXISTS serving.imagegen_task (id BIGINT PRIMARY KEY, adapter_artifact_id BIGINT)");
        jdbcTemplate.execute("CREATE TABLE IF NOT EXISTS eval.eval_task (id BIGINT PRIMARY KEY, artifact_id BIGINT)");
        jdbcTemplate.execute("CREATE TABLE IF NOT EXISTS eval.eval_result (id BIGINT PRIMARY KEY, artifact_id BIGINT)");
        jdbcTemplate.execute("CREATE TABLE IF NOT EXISTS training.training_job (id BIGINT PRIMARY KEY, output_artifact_id BIGINT, status VARCHAR(16))");
        jdbcTemplate.execute("CREATE SCHEMA IF NOT EXISTS base_model");
        jdbcTemplate.execute("CREATE SCHEMA IF NOT EXISTS dataset");
        jdbcTemplate.execute("CREATE SCHEMA IF NOT EXISTS admin");
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS admin.system_setting (
                  id BIGINT PRIMARY KEY, tenant_id BIGINT, config_key VARCHAR(128),
                  config_value VARCHAR(2048), encrypted BOOLEAN DEFAULT false,
                  updated_at TIMESTAMPTZ DEFAULT now())
                """);
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS base_model.base_model (
                  id BIGINT PRIMARY KEY, source VARCHAR(16), source_repo_id VARCHAR(256),
                  license_type VARCHAR(32), license_commercial_ok BOOLEAN, tags TEXT, task_type VARCHAR(64))
                """);
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS dataset.dataset (
                  id BIGINT PRIMARY KEY, origin VARCHAR(32), source_repo_id VARCHAR(256),
                  license_json TEXT, deleted SMALLINT DEFAULT 0)
                """);
    }

    @Test
    @DisplayName("注册并查询制品（Happy）")
    void registerAndQuery() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/artifacts")
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("it-art-" + UUID.randomUUID())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.artifactType").value("adapter"))
                .andExpect(jsonPath("$.data.stage").value("DEV"))
                .andExpect(jsonPath("$.data.status").value("registered"))
                .andReturn();
        long id = objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data").path("id").asLong();

        mockMvc.perform(get("/api/v1/artifacts/{id}", id).header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.storageUri").value("s3://maas-artifacts/training/tenant-0/1/"));

        mockMvc.perform(get("/api/v1/artifacts/{id}/governance", id).header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.evaluationPresent").value(false))
                .andExpect(jsonPath("$.data.modelCardComplete").value(false))
                .andExpect(jsonPath("$.data.releaseReady").value(false))
                .andExpect(jsonPath("$.data.blockers.length()").value(2));

        // 晋级到 STAGING
        mockMvc.perform(post("/api/v1/artifacts/{id}/promote", id)
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"stage\":\"STAGING\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.stage").value("STAGING"));
    }

    @Test
    @DisplayName("确定性 Model Card 草稿")
    void draftModelCard() throws Exception {
        MvcResult created = mockMvc.perform(post("/api/v1/artifacts")
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("it-draft-" + UUID.randomUUID())))
                .andExpect(status().isOk()).andReturn();
        long id = objectMapper.readTree(created.getResponse().getContentAsString())
                .path("data").path("id").asLong();
        mockMvc.perform(post("/api/v1/artifacts/{id}/model-card/draft", id)
                        .header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.modelCardJson").isNotEmpty())
                .andExpect(jsonPath("$.data.missingFields.length()").value(3));
    }

    @Test
    @DisplayName("占位内容不能保存为 Model Card")
    void placeholderModelCardRejected() throws Exception {
        MvcResult created = mockMvc.perform(post("/api/v1/artifacts")
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("it-placeholder-" + UUID.randomUUID())))
                .andExpect(status().isOk()).andReturn();
        long id = objectMapper.readTree(created.getResponse().getContentAsString())
                .path("data").path("id").asLong();
        String card = objectMapper.writeValueAsString(Map.of(
                "schemaVersion", 1, "intendedUse", "无", "outOfScope", "待补充",
                "trainingData", "内部数据", "limitations", "test", "license", "Internal-Only"));
        mockMvc.perform(put("/api/v1/artifacts/{id}/model-card", id)
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("modelCardJson", card))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("占位内容")));
    }

    @Test
    @DisplayName("Model Card + 评测门禁后才能晋级 PROD")
    void releaseGate() throws Exception {
        MvcResult created = mockMvc.perform(post("/api/v1/artifacts")
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("it-gate-" + UUID.randomUUID())))
                .andExpect(status().isOk()).andReturn();
        long id = objectMapper.readTree(created.getResponse().getContentAsString())
                .path("data").path("id").asLong();
        AuditUser.set("42", "alice");
        try {
            mockMvc.perform(post("/api/v1/artifacts/{id}/promote", id)
                            .header("X-Tenant-Id", TENANT)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"stage\":\"STAGING\"}"))
                    .andExpect(status().isOk());
        } finally {
            AuditUser.clear();
        }

        // 无评测/无 Model Card → 409
        mockMvc.perform(post("/api/v1/artifacts/{id}/promote", id)
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"stage\":\"PROD\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(40906));

        // 缺字段 → 400
        mockMvc.perform(put("/api/v1/artifacts/{id}/model-card", id)
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "modelCardJson", "{\"schemaVersion\":1}"))))
                .andExpect(status().isBadRequest());

        // 完整 Card + 通过评测
        String card = objectMapper.writeValueAsString(Map.of(
                "schemaVersion", 1, "intendedUse", "银行客服坐席问答辅助",
                "outOfScope", "不用于信贷审批或医疗诊断",
                "trainingData", "内部脱敏客服对话，2026-01 至 2026-06",
                "limitations", "int4 量化可能带来精度损失，需人工复核",
                "license", "Internal-Only"));
        mockMvc.perform(put("/api/v1/artifacts/{id}/model-card", id)
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("modelCardJson", card))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.complete").value(true));
        mockMvc.perform(post("/api/v1/artifacts/{id}/eval-summary", id)
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "evalSummaryJson", "{\"score\":0.9,\"gatePassed\":true}"))))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/artifacts/{id}/promote", id)
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"stage\":\"PROD\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.stage").value("PROD"))
                .andExpect(jsonPath("$.data.status").value("available"))
                .andExpect(jsonPath("$.data.releaseReady").value(true));

        mockMvc.perform(get("/api/v1/artifacts/{id}/audit", id)
                        .header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].action").value("PROMOTE"))
                .andExpect(jsonPath("$.data[0].fromStage").value("STAGING"))
                .andExpect(jsonPath("$.data[0].toStage").value("PROD"))
                .andExpect(jsonPath("$.data[0].toStatus").value("available"))
                .andExpect(jsonPath("$.data[0].actor").value("system"))
                .andExpect(jsonPath("$.data[1].action").value("EVAL_SUMMARY_UPDATE"))
                .andExpect(jsonPath("$.data[2].action").value("MODEL_CARD_UPDATE"))
                .andExpect(jsonPath("$.data[3].action").value("PROMOTE"))
                .andExpect(jsonPath("$.data[3].toStage").value("STAGING"))
                .andExpect(jsonPath("$.data[3].actor").value("42"));

        // PROD 后 Model Card 只读
        mockMvc.perform(put("/api/v1/artifacts/{id}/model-card", id)
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("modelCardJson", card))))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("缺少存储地址注册（Bad）")
    void registerMissingStorageUri() throws Exception {
        String json = objectMapper.writeValueAsString(Map.of(
                "name", "bad-" + UUID.randomUUID(), "artifactType", "adapter", "sourceType", "training"));
        mockMvc.perform(post("/api/v1/artifacts")
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40000));
    }

    @Test
    @DisplayName("公开卡草稿、预检与 HF 导出")
    void publicModelCardExport() throws Exception {
        long id = prodArtifact("it-public-" + UUID.randomUUID());
        MvcResult draft = mockMvc.perform(post("/api/v1/artifacts/{id}/public-model-card/draft", id)
                        .header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.publicationStatus").value("draft"))
                .andReturn();
        String publicCard = publicCard("Qwen/Qwen2.5-7B-Instruct");
        mockMvc.perform(put("/api/v1/artifacts/{id}/public-model-card", id)
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("publicModelCardJson", publicCard))))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/artifacts/{id}/public-model-card/preflight", id)
                        .header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.ready").value(true))
                .andExpect(jsonPath("$.data.failCount").value(0));
        mockMvc.perform(post("/api/v1/artifacts/{id}/public-model-card/export", id)
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"target\":\"huggingface\",\"acknowledgeWarnings\":true}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/v1/artifacts/{id}/public-model-card/submit", id)
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"acknowledgeWarnings\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.publicationStatus").value("pending_approval"));
        mockMvc.perform(post("/api/v1/artifacts/{id}/public-model-card/approve", id)
                        .header("X-Tenant-Id", TENANT)
                        .header("X-User-Role", "PLATFORM_ADMIN")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"note\":\"approved\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.publicationStatus").value("approved"));
        mockMvc.perform(post("/api/v1/artifacts/{id}/public-model-card/export", id)
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"target\":\"huggingface\",\"acknowledgeWarnings\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.readme").value(org.hamcrest.Matchers.containsString("license: \"apache-2.0\"")))
                .andExpect(jsonPath("$.data.readme").value(org.hamcrest.Matchers.containsString("## Intended Use")))
                .andExpect(jsonPath("$.data.publicationId").isString());
        mockMvc.perform(post("/api/v1/artifacts/{id}/public-model-card/publish", id)
                        .header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.publicationStatus").value("published"));
        mockMvc.perform(get("/api/v1/artifacts/{id}/audit", id)
                        .header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].action").value("PUBLIC_PUBLISH"))
                .andExpect(jsonPath("$.data[1].action").value("PUBLIC_EXPORT"));
        mockMvc.perform(get("/api/v1/artifacts/publication-platforms")
                        .header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].code").value("huggingface"))
                .andExpect(jsonPath("$.data[1].code").value("modelscope"));
        // draft 至少返回内部事实，便于人工补全
        String draftJson = objectMapper.readTree(draft.getResponse().getContentAsString())
                .path("data").path("publicCardJson").asText();
        org.junit.jupiter.api.Assertions.assertTrue(draftJson.contains("intendedUse"));
    }

    @Test
    @DisplayName("公开预检拦截敏感信息")
    void publicPreflightSensitive() throws Exception {
        long id = prodArtifact("it-public-sensitive-" + UUID.randomUUID());
        String publicCard = publicCard("Qwen/Qwen2.5-7B-Instruct")
                .replace("内部脱敏客服对话", "tenant_id=42 内部脱敏客服对话");
        mockMvc.perform(put("/api/v1/artifacts/{id}/public-model-card", id)
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("publicModelCardJson", publicCard))))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/artifacts/{id}/public-model-card/preflight", id)
                        .header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.ready").value(false))
                .andExpect(jsonPath("$.data.failCount").value(org.hamcrest.Matchers.greaterThan(0)));
        mockMvc.perform(post("/api/v1/artifacts/{id}/public-model-card/submit", id)
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"acknowledgeWarnings\":true}"))
                .andExpect(status().isConflict());
    }

    @Test
    @DisplayName("公开卡版本 diff 与回滚")
    void publicCardVersionDiffRollback() throws Exception {
        long id = prodArtifact("it-public-version-" + UUID.randomUUID());
        String first = publicCard("Qwen/Qwen2.5-7B-Instruct");
        mockMvc.perform(put("/api/v1/artifacts/{id}/public-model-card", id)
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("publicModelCardJson", first))))
                .andExpect(status().isOk());
        java.util.Map<String, Object> changed = new java.util.LinkedHashMap<>(
                objectMapper.readValue(first, java.util.Map.class));
        changed.put("publicName", "finance-qa-lora-v2");
        String second = objectMapper.writeValueAsString(changed);
        mockMvc.perform(put("/api/v1/artifacts/{id}/public-model-card", id)
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("publicModelCardJson", second))))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/artifacts/{id}/public-model-card/versions", id)
                        .header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].versionNo").value(2));
        mockMvc.perform(get("/api/v1/artifacts/{id}/public-model-card/diff", id)
                        .header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].field").value("publicName"))
                .andExpect(jsonPath("$.data[0].after").value("finance-qa-lora-v2"));
        mockMvc.perform(post("/api/v1/artifacts/{id}/public-model-card/rollback", id)
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"version\":1}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.publicationStatus").value("draft"))
                .andExpect(jsonPath("$.data.version").value(3));
        mockMvc.perform(get("/api/v1/artifacts/{id}/public-model-card", id)
                        .header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.publicCardJson").value(org.hamcrest.Matchers.containsString("finance-qa-lora\"")));
    }

    @Test
    @DisplayName("基座许可证缺失时快速通道仅警告")
    void publicationLaneWarnsMissingLicense() throws Exception {
        jdbcTemplate.update("""
                INSERT INTO base_model.base_model
                  (id,source,source_repo_id,license_type,license_commercial_ok,tags,task_type)
                VALUES (3,'hf','hf-internal-testing/tiny-random-gpt2','',false,'','text-generation')
                ON CONFLICT (id) DO NOTHING
                """);
        jdbcTemplate.update("""
                INSERT INTO compress.compression_job
                  (id,source_model_id,source_artifact_id,output_artifact_id,method,target_quant,calibration_dataset_id)
                VALUES (4001,3,NULL,NULL,'gguf','Q4_K_M',NULL)
                ON CONFLICT (id) DO NOTHING
                """);
        MvcResult created = mockMvc.perform(post("/api/v1/artifacts")
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "it-nolicense-" + UUID.randomUUID(), "artifactType", "quantized",
                                "sourceType", "compression", "sourceJobId", 4001L, "baseModelId", 3L,
                                "storageUri", "s3://maas-artifacts/compress/tenant-0/nolicense/",
                                "format", "gguf", "sizeBytes", 128L, "checksum", "n"))))
                .andExpect(status().isOk()).andReturn();
        long id = objectMapper.readTree(created.getResponse().getContentAsString())
                .path("data").path("id").asLong();
        mockMvc.perform(get("/api/v1/artifacts/{id}/publication/lane", id)
                        .header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.lane").value("fast"))
                .andExpect(jsonPath("$.data.eligible").value(true))
                .andExpect(jsonPath("$.data.warnings[0]").value(org.hamcrest.Matchers.containsString("缺少可识别的公开许可证")));
    }

    @Test
    @DisplayName("压缩链缺失 baseModelId 时从血缘解析基座")
    void publicationLaneResolvesLineage() throws Exception {
        jdbcTemplate.update("""
                INSERT INTO base_model.base_model
                  (id,source,source_repo_id,license_type,license_commercial_ok,tags,task_type)
                VALUES (2,'hf','Qwen/Qwen2.5-7B-Instruct','',true,
                        '["license:apache-2.0","text-generation"]','text-generation')
                ON CONFLICT (id) DO NOTHING
                """);
        jdbcTemplate.update("""
                INSERT INTO compress.compression_job
                  (id,source_model_id,source_artifact_id,output_artifact_id,method,target_quant,calibration_dataset_id)
                VALUES (3001,2,NULL,NULL,'prune',NULL,NULL)
                ON CONFLICT (id) DO NOTHING
                """);
        MvcResult prune = mockMvc.perform(post("/api/v1/artifacts")
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "it-prune-" + UUID.randomUUID(), "artifactType", "quantized",
                                "sourceType", "compression", "sourceJobId", 3001L, "baseModelId", 2L,
                                "storageUri", "s3://maas-artifacts/compress/tenant-0/prune/",
                                "format", "safetensors", "sizeBytes", 128L, "checksum", "p"))))
                .andExpect(status().isOk()).andReturn();
        long pruneId = objectMapper.readTree(prune.getResponse().getContentAsString())
                .path("data").path("id").asLong();
        jdbcTemplate.update("""
                INSERT INTO compress.compression_job
                  (id,source_model_id,source_artifact_id,output_artifact_id,method,target_quant,calibration_dataset_id)
                VALUES (3002,NULL,?,NULL,'awq','int4',NULL)
                ON CONFLICT (id) DO NOTHING
                """, pruneId);
        MvcResult awq = mockMvc.perform(post("/api/v1/artifacts")
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "it-awq-" + UUID.randomUUID(), "artifactType", "quantized",
                                "sourceType", "compression", "sourceJobId", 3002L,
                                "parentArtifactId", pruneId,
                                "storageUri", "s3://maas-artifacts/compress/tenant-0/awq/",
                                "format", "safetensors", "sizeBytes", 128L, "checksum", "a"))))
                .andExpect(status().isOk()).andReturn();
        long awqId = objectMapper.readTree(awq.getResponse().getContentAsString())
                .path("data").path("id").asLong();
        mockMvc.perform(get("/api/v1/artifacts/{id}/publication/lane", awqId)
                        .header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.lane").value("fast"))
                .andExpect(jsonPath("$.data.baseModel").value("Qwen/Qwen2.5-7B-Instruct"))
                .andExpect(jsonPath("$.data.method").value("awq"));
    }

    @Test
    @DisplayName("快速通道一键审批并导出")
    void fastPublish() throws Exception {
        jdbcTemplate.update("""
                INSERT INTO base_model.base_model
                  (id,source,source_repo_id,license_type,license_commercial_ok,tags,task_type)
                VALUES (1,'hf','Qwen/Qwen2.5-7B-Instruct','apache',true,
                        '["text-generation","license:apache-2.0"]','text-generation')
                ON CONFLICT (id) DO NOTHING
                """);
        jdbcTemplate.update("""
                INSERT INTO compress.compression_job
                  (id,source_artifact_id,output_artifact_id,method,target_quant,calibration_dataset_id)
                VALUES (1001,NULL,NULL,'gguf','Q4_K_M',NULL)
                ON CONFLICT (id) DO NOTHING
                """);
        MvcResult created = mockMvc.perform(post("/api/v1/artifacts")
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(compressionBody("it-fast-publish-" + UUID.randomUUID())))
                .andExpect(status().isOk()).andReturn();
        long id = objectMapper.readTree(created.getResponse().getContentAsString())
                .path("data").path("id").asLong();
        String card = objectMapper.writeValueAsString(Map.of(
                "schemaVersion", 1, "intendedUse", "银行客服坐席问答辅助",
                "outOfScope", "不用于信贷审批或医疗诊断",
                "trainingData", "基于公开基座模型压缩，未使用内部训练数据",
                "limitations", "量化可能带来精度损失", "license", "Internal-Only"));
        mockMvc.perform(put("/api/v1/artifacts/{id}/model-card", id)
                        .header("X-Tenant-Id", TENANT).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("modelCardJson", card))))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/artifacts/{id}/eval-summary", id)
                        .header("X-Tenant-Id", TENANT).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "evalSummaryJson", "{\"score\":0.9,\"gatePassed\":true}"))))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/artifacts/{id}/promote", id)
                        .header("X-Tenant-Id", TENANT).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"stage\":\"STAGING\"}")).andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/artifacts/{id}/promote", id)
                        .header("X-Tenant-Id", TENANT).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"stage\":\"PROD\"}")).andExpect(status().isOk());
        String publicCard = publicCard("Qwen/Qwen2.5-7B-Instruct");
        mockMvc.perform(post("/api/v1/artifacts/{id}/public-model-card/fast-publish", id)
                        .header("X-Tenant-Id", TENANT).header("X-User-Role", "TENANT_ADMIN")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "publicModelCardJson", publicCard, "target", "huggingface",
                                "attestation", true))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.export.readme").value(org.hamcrest.Matchers.containsString("## Intended Use")));
        mockMvc.perform(get("/api/v1/artifacts/{id}/public-model-card", id)
                        .header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.publicationStatus").value("exported"));
        mockMvc.perform(get("/api/v1/artifacts/{id}/audit", id)
                        .header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].action").value("PUBLIC_FAST_PUBLISH"));
    }

    @Test
    @DisplayName("租户策略关闭自动审批时快速发布转待审批")
    void fastPublishRequiresApprovalByPolicy() throws Exception {
        jdbcTemplate.update("""
                INSERT INTO admin.system_setting (id,tenant_id,config_key,config_value)
                VALUES (999,0,'artifact.publication.fast_auto_approve','false')
                """);
        jdbcTemplate.update("""
                INSERT INTO base_model.base_model
                  (id,source,source_repo_id,license_type,license_commercial_ok,tags,task_type)
                VALUES (1,'hf','Qwen/Qwen2.5-7B-Instruct','apache',true,
                        '["text-generation","license:apache-2.0"]','text-generation')
                ON CONFLICT (id) DO NOTHING
                """);
        jdbcTemplate.update("""
                INSERT INTO compress.compression_job
                  (id,source_artifact_id,output_artifact_id,method,target_quant,calibration_dataset_id)
                VALUES (1001,NULL,NULL,'gguf','Q4_K_M',NULL)
                ON CONFLICT (id) DO NOTHING
                """);
        MvcResult created = mockMvc.perform(post("/api/v1/artifacts")
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(compressionBody("it-fast-policy-" + UUID.randomUUID())))
                .andExpect(status().isOk()).andReturn();
        long id = objectMapper.readTree(created.getResponse().getContentAsString())
                .path("data").path("id").asLong();
        String card = objectMapper.writeValueAsString(Map.of(
                "schemaVersion", 1, "intendedUse", "银行客服坐席问答辅助",
                "outOfScope", "不用于信贷审批或医疗诊断",
                "trainingData", "基于公开基座模型压缩", "limitations", "量化可能带来精度损失",
                "license", "Internal-Only"));
        mockMvc.perform(put("/api/v1/artifacts/{id}/model-card", id)
                        .header("X-Tenant-Id", TENANT).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("modelCardJson", card))))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/artifacts/{id}/eval-summary", id)
                        .header("X-Tenant-Id", TENANT).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "evalSummaryJson", "{\"score\":0.9,\"gatePassed\":true}"))))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/artifacts/{id}/promote", id)
                        .header("X-Tenant-Id", TENANT).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"stage\":\"STAGING\"}")).andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/artifacts/{id}/promote", id)
                        .header("X-Tenant-Id", TENANT).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"stage\":\"PROD\"}")).andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/artifacts/{id}/public-model-card/fast-publish", id)
                        .header("X-Tenant-Id", TENANT).header("X-User-Role", "TENANT_ADMIN")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "publicModelCardJson", publicCard("Qwen/Qwen2.5-7B-Instruct"),
                                "target", "huggingface", "attestation", true))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.needsApproval").value(true))
                .andExpect(jsonPath("$.data.status").value("pending_approval"))
                .andExpect(jsonPath("$.data.export").doesNotExist());
    }

    @Test
    @DisplayName("公开衍生压缩走快速通道并自动生成公开卡")
    void publicationFastLaneDraft() throws Exception {
        jdbcTemplate.update("""
                INSERT INTO base_model.base_model
                  (id,source,source_repo_id,license_type,license_commercial_ok,tags,task_type)
                VALUES (1,'hf','Qwen/Qwen2.5-7B-Instruct','apache',true,
                        '["text-generation","license:apache-2.0"]','text-generation')
                ON CONFLICT (id) DO NOTHING
                """);
        jdbcTemplate.update("""
                INSERT INTO compress.compression_job
                  (id,source_artifact_id,output_artifact_id,method,target_quant,calibration_dataset_id)
                VALUES (1001,NULL,NULL,'gguf','Q4_K_M',NULL)
                ON CONFLICT (id) DO NOTHING
                """);
        MvcResult created = mockMvc.perform(post("/api/v1/artifacts")
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(compressionBody("it-lane-" + UUID.randomUUID())))
                .andExpect(status().isOk()).andReturn();
        long id = objectMapper.readTree(created.getResponse().getContentAsString())
                .path("data").path("id").asLong();
        mockMvc.perform(get("/api/v1/artifacts/{id}/publication/lane", id)
                        .header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.lane").value("fast"))
                .andExpect(jsonPath("$.data.baseModel").value("Qwen/Qwen2.5-7B-Instruct"));
        mockMvc.perform(post("/api/v1/artifacts/{id}/public-model-card/draft", id)
                        .header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.publicCardJson").value(org.hamcrest.Matchers.containsString("Qwen2.5-7B-Instruct-gguf-Q4_K_M")));
    }

    @Test
    @DisplayName("压缩 DEV 制品清理请求、取消恢复")
    void cleanupRequestAndCancel() throws Exception {
        MvcResult created = mockMvc.perform(post("/api/v1/artifacts")
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(compressionBody("it-cleanup-" + UUID.randomUUID())))
                .andExpect(status().isOk()).andReturn();
        long id = objectMapper.readTree(created.getResponse().getContentAsString())
                .path("data").path("id").asLong();
        MvcResult requested = mockMvc.perform(post("/api/v1/artifacts/{id}/cleanup", id)
                        .header("X-Tenant-Id", TENANT).header("X-User-Role", "TENANT_ADMIN")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"test cleanup\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("pending"))
                .andReturn();
        long jobId = objectMapper.readTree(requested.getResponse().getContentAsString())
                .path("data").path("id").asLong();
        mockMvc.perform(post("/api/v1/artifacts/cleanup/{jobId}/cancel", jobId)
                        .header("X-Tenant-Id", TENANT).header("X-User-Role", "TENANT_ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("cancelled"));
        mockMvc.perform(get("/api/v1/artifacts/{id}", id).header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("registered"));
    }

    @Test
    @DisplayName("legal hold 阻止制品清理")
    void legalHoldBlocksCleanup() throws Exception {
        MvcResult created = mockMvc.perform(post("/api/v1/artifacts")
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(compressionBody("it-legal-" + UUID.randomUUID())))
                .andExpect(status().isOk()).andReturn();
        long id = objectMapper.readTree(created.getResponse().getContentAsString())
                .path("data").path("id").asLong();
        mockMvc.perform(post("/api/v1/artifacts/{id}/retention-policy", id)
                        .header("X-Tenant-Id", TENANT).header("X-User-Role", "TENANT_ADMIN")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"legalHold\":true,\"reason\":\"legal\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.eligible").value(false));
        mockMvc.perform(post("/api/v1/artifacts/{id}/cleanup", id)
                        .header("X-Tenant-Id", TENANT).header("X-User-Role", "TENANT_ADMIN")
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("legal hold")));
    }

    @Test
    @DisplayName("非 DEV 制品不可清理")
    void cleanupRequiresDev() throws Exception {
        MvcResult created = mockMvc.perform(post("/api/v1/artifacts")
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(compressionBody("it-cleanup-stage-" + UUID.randomUUID())))
                .andExpect(status().isOk()).andReturn();
        long id = objectMapper.readTree(created.getResponse().getContentAsString())
                .path("data").path("id").asLong();
        mockMvc.perform(post("/api/v1/artifacts/{id}/promote", id)
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"stage\":\"STAGING\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/artifacts/{id}/cleanup", id)
                        .header("X-Tenant-Id", TENANT).header("X-User-Role", "TENANT_ADMIN")
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isConflict());
    }

    @Test
    @DisplayName("清理缓冲到期后物理删除")
    void cleanupPurgeDue() throws Exception {
        MvcResult created = mockMvc.perform(post("/api/v1/artifacts")
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(compressionBody("it-purge-" + UUID.randomUUID())))
                .andExpect(status().isOk()).andReturn();
        long id = objectMapper.readTree(created.getResponse().getContentAsString())
                .path("data").path("id").asLong();
        mockMvc.perform(post("/api/v1/artifacts/{id}/cleanup", id)
                        .header("X-Tenant-Id", TENANT).header("X-User-Role", "TENANT_ADMIN")
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk());
        jdbcTemplate.update("""
                UPDATE artifact.artifact_cleanup_job
                SET purge_after=now() - interval '1 minute' WHERE artifact_id=?
                """, id);
        cleanupService.purgeDue();
        Long remaining = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM artifact.model_artifact WHERE id=?", Long.class, id);
        assertEquals(0L, remaining);
        assertEquals("purged", jdbcTemplate.queryForObject(
                "SELECT status FROM artifact.artifact_cleanup_job WHERE artifact_id=?", String.class, id));
    }

    private String compressionBody(String name) throws Exception {
        return objectMapper.writeValueAsString(Map.of(
                "name", name, "artifactType", "quantized", "sourceType", "compression",
                "sourceJobId", 1001L, "baseModelId", 1L,
                "storageUri", "s3://maas-artifacts/compress/tenant-0/" + name + "/",
                "format", "safetensors", "sizeBytes", 128L, "checksum", "abc123"));
    }

    private long prodArtifact(String name) throws Exception {
        MvcResult created = mockMvc.perform(post("/api/v1/artifacts")
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(name)))
                .andExpect(status().isOk()).andReturn();
        long id = objectMapper.readTree(created.getResponse().getContentAsString())
                .path("data").path("id").asLong();
        String card = objectMapper.writeValueAsString(Map.of(
                "schemaVersion", 1, "intendedUse", "银行客服坐席问答辅助",
                "outOfScope", "不用于信贷审批或医疗诊断",
                "trainingData", "内部脱敏客服对话，2026-01 至 2026-06",
                "limitations", "int4 量化可能带来精度损失，需人工复核",
                "license", "Internal-Only"));
        mockMvc.perform(put("/api/v1/artifacts/{id}/model-card", id)
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("modelCardJson", card))))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/artifacts/{id}/eval-summary", id)
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "evalSummaryJson", "{\"score\":0.9,\"gatePassed\":true}"))))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/artifacts/{id}/promote", id)
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"stage\":\"STAGING\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/artifacts/{id}/promote", id)
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"stage\":\"PROD\"}"))
                .andExpect(status().isOk());
        return id;
    }

    private String publicCard(String baseModel) throws Exception {
        java.util.Map<String, Object> card = new java.util.LinkedHashMap<>();
        card.put("schemaVersion", 1);
        card.put("publicName", "finance-qa-lora");
        card.put("publicVersion", "v1");
        card.put("license", "Apache-2.0");
        card.put("baseModel", baseModel);
        card.put("baseModelLicense", "Apache-2.0");
        card.put("languages", java.util.List.of("zh", "en"));
        card.put("taskType", "text-generation");
        card.put("pipelineTag", "text-generation");
        card.put("tags", java.util.List.of("finance", "qa"));
        card.put("intendedUse", "面向银行客服坐席的问答辅助，输出需人工复核");
        card.put("outOfScope", "不用于信贷审批、医疗诊断或法律意见");
        card.put("trainingDataSummary", "内部脱敏客服对话，2026-01 至 2026-06");
        card.put("limitations", "长尾术语和超长上下文效果有限，需人工复核");
        card.put("evaluationSummary", "内部金融问答集，score=0.9，门禁通过");
        card.put("publicContact", "ml-platform@company.com");
        card.put("commercialUse", true);
        card.put("accessType", "open");
        return objectMapper.writeValueAsString(card);
    }

    private String body(String name) throws Exception {
        return objectMapper.writeValueAsString(Map.of(
                "name", name, "artifactType", "adapter", "sourceType", "training",
                "sourceJobId", 1001L, "baseModelId", 1L,
                "storageUri", "s3://maas-artifacts/training/tenant-0/1/",
                "format", "json", "sizeBytes", 128L, "checksum", "abc123"));
    }
}
