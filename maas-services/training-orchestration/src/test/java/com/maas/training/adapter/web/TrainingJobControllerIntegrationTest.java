package com.maas.training.adapter.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.training.domain.entity.TrainingJob;
import com.maas.training.domain.port.CatalogClient;
import com.maas.training.domain.repository.TrainingJobRepository;
import com.maas.training.domain.vo.JobStatus;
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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 训练任务 Controller 集成测试。
 *
 * <p>分层：adapter/web。真实 PostgreSQL（Testcontainers）+ Flyway；跨服务目录用假实现替代。</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@Transactional
@Testcontainers
@Import(TrainingJobControllerIntegrationTest.FakeCatalogConfig.class)
class TrainingJobControllerIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:15")
            .withDatabaseName("maas_training")
            .withUsername("maas")
            .withPassword("maas");

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", TrainingJobControllerIntegrationTest::jdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    private static String jdbcUrl() {
        String url = POSTGRES.getJdbcUrl();
        return url.contains("?") ? url + "&stringtype=unspecified&currentSchema=training" : url + "?stringtype=unspecified&currentSchema=training";
    }

    private static final String TENANT = "0";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private TrainingJobRepository jobRepository;

    @Test
    @DisplayName("创建并查询训练任务（Happy）")
    void createAndQuery() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/training-jobs")
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("it-tj-" + UUID.randomUUID(), 1L, 2L)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.status").value("pending"))
                .andExpect(jsonPath("$.data.method").value("lora"))
                .andExpect(jsonPath("$.data.progress").value(0))
                .andReturn();
        long id = objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data").path("id").asLong();
        mockMvc.perform(get("/api/v1/training-jobs/{id}", id).header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.baseModelId").value("1"))
                .andExpect(jsonPath("$.data.datasetId").value("2"));
    }

    @Test
    @DisplayName("引用不可用数据集（Bad）")
    void createWithUnavailableDataset() throws Exception {
        mockMvc.perform(post("/api/v1/training-jobs")
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("it-tj-bad-" + UUID.randomUUID(), 1L, 8888L)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(41001));
    }

    @Test
    @DisplayName("暂停训练任务：公共与内部接口均置 paused 且幂等")
    void pauseJob() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/training-jobs")
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("it-tj-pause-" + UUID.randomUUID(), 1L, 2L)))
                .andExpect(status().isOk())
                .andReturn();
        long id = objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data").path("id").asLong();
        // 置为 running，模拟运行时执行中
        TrainingJob job = jobRepository.findById(id).orElseThrow();
        job.setStatus(JobStatus.RUNNING);
        jobRepository.update(job);

        mockMvc.perform(post("/api/v1/training-jobs/{id}/pause", id).header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("paused"));

        // 内部接口（scheduler 调用）幂等：已 paused 仍返回 200
        mockMvc.perform(post("/internal/training-jobs/{id}/pause", id).header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        // paused 可取消
        mockMvc.perform(post("/api/v1/training-jobs/{id}/cancel", id).header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("cancelled"));
    }

    @Test
    @DisplayName("节点离线通知：该节点在途 RUNNING 任务置 failed")
    void nodeOfflineMarksRunningFailed() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/training-jobs")
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("it-tj-offline-" + UUID.randomUUID(), 1L, 2L)))
                .andExpect(status().isOk())
                .andReturn();
        long id = objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data").path("id").asLong();
        TrainingJob job = jobRepository.findById(id).orElseThrow();
        job.setStatus(JobStatus.RUNNING);
        job.setEngineJobId("node-x");
        jobRepository.update(job);

        mockMvc.perform(post("/internal/training-jobs/node-offline")
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nodeId\":\"node-x\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").value(1));

        mockMvc.perform(get("/api/v1/training-jobs/{id}", id).header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("failed"));
    }

    @Test
    @DisplayName("暂停后续跑：PAUSED→QUEUED 并标记从检查点续跑")
    void pauseThenResume() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/training-jobs")
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("it-tj-resume-" + UUID.randomUUID(), 1L, 2L)))
                .andExpect(status().isOk())
                .andReturn();
        long id = objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data").path("id").asLong();
        TrainingJob job = jobRepository.findById(id).orElseThrow();
        job.setStatus(JobStatus.RUNNING);
        jobRepository.update(job);

        mockMvc.perform(post("/api/v1/training-jobs/{id}/pause", id).header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("paused"));

        mockMvc.perform(post("/api/v1/training-jobs/{id}/resume", id).header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("queued"))
                .andExpect(jsonPath("$.data.checkpointPath").value("latest"));
    }

    @Test
    @DisplayName("重试/放弃/复活：FAILED→QUEUED→FAILED→ABANDONED→QUEUED")
    void retryAbandonRevive() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/training-jobs")
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("it-tj-retry-" + UUID.randomUUID(), 1L, 2L)))
                .andExpect(status().isOk())
                .andReturn();
        long id = objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data").path("id").asLong();

        // 模拟失败
        TrainingJob job = jobRepository.findById(id).orElseThrow();
        job.markRunning();
        job.markFailed("boom");
        jobRepository.update(job);

        // 手动重试 → queued，retryCount=1
        mockMvc.perform(post("/api/v1/training-jobs/{id}/retry", id).header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("queued"))
                .andExpect(jsonPath("$.data.retryCount").value(1));

        // 再次失败 → 放弃 → abandoned
        TrainingJob failed = jobRepository.findById(id).orElseThrow();
        failed.markFailed("boom2");
        jobRepository.update(failed);
        mockMvc.perform(post("/api/v1/training-jobs/{id}/abandon", id).header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("abandoned"));

        // 人工复活 → queued，retryCount=0
        mockMvc.perform(post("/api/v1/training-jobs/{id}/revive", id).header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("queued"))
                .andExpect(jsonPath("$.data.retryCount").value(0));
    }

    @Test
    @DisplayName("编辑训练任务：轻量/调度字段与状态约束；配方清单接口")
    void updateJobAndTrainers() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/training-jobs")
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("it-tj-edit-" + UUID.randomUUID(), 1L, 2L)))
                .andExpect(status().isOk())
                .andReturn();
        long id = objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data").path("id").asLong();

        // 未派发：模型/数据集/输出可改
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch(
                        "/api/v1/training-jobs/{id}", id)
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"baseModelId\":1,\"datasetId\":2,\"outputName\":\"it-out\",\"outputPath\":\"proj/x\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.outputName").value("it-out"))
                .andExpect(jsonPath("$.data.outputPath").value("proj/x"));

        // 轻量+调度（pending 允许）
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch(
                        "/api/v1/training-jobs/{id}", id)
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"renamed\",\"priority\":5,\"gpuCount\":2,\"trainerId\":\"hf-peft-fsdp\",\"autoRetry\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("renamed"))
                .andExpect(jsonPath("$.data.priority").value(5))
                .andExpect(jsonPath("$.data.gpuCount").value(2))
                .andExpect(jsonPath("$.data.trainerId").value("hf-peft-fsdp"))
                .andExpect(jsonPath("$.data.autoRetry").value(false));

        // 运行中仅轻量可改：调度/数据/输出字段拒绝（422）
        TrainingJob running = jobRepository.findById(id).orElseThrow();
        running.setStatus(JobStatus.RUNNING);
        jobRepository.update(running);
        for (String forbidden : new String[]{"{\"gpuCount\":3}", "{\"outputName\":\"nope\"}",
                "{\"baseModelId\":5}", "{\"baseModelVariant\":\"v\"}", "{\"resumeFrom\":\"latest\"}"}) {
            mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch(
                            "/api/v1/training-jobs/{id}", id)
                            .header("X-Tenant-Id", TENANT)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(forbidden))
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.code").value(42207));
        }
        // 运行中轻量可改
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch(
                        "/api/v1/training-jobs/{id}", id)
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"priority\":9,\"description\":\"d2\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.priority").value(9))
                .andExpect(jsonPath("$.data.description").value("d2"));

        // 配方清单接口可达
        mockMvc.perform(get("/api/v1/training-jobs/trainers").header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));
    }

    @Test
    @DisplayName("子集契约：创建携带 trainSubsetId 可存回显；未派发可改")
    void subsetContract() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/training-jobs")
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.ofEntries(
                                Map.entry("name", "it-tj-subset-" + UUID.randomUUID()),
                                Map.entry("baseModelId", 1L), Map.entry("datasetId", 2L),
                                Map.entry("method", "lora"), Map.entry("trainSubsetId", 5555L),
                                Map.entry("validationSubsetId", 6666L)))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.trainSubsetId").value(5555))
                .andExpect(jsonPath("$.data.validationSubsetId").value(6666))
                .andReturn();
        long id = objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data").path("id").asLong();
        // 未派发：可改子集
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch(
                        "/api/v1/training-jobs/{id}", id)
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"testSubsetId\":7777}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.testSubsetId").value(7777));
    }

    @Test
    @DisplayName("向导字段：新字段可存回显；旧请求兼容（新字段为空）")
    void wizardFieldsAndCompat() throws Exception {
        String name = "it-tj-wizard-" + UUID.randomUUID();
        // 新字段（向导开关默认关：接受并存储，不做严格校验）
        mockMvc.perform(post("/api/v1/training-jobs")
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.ofEntries(
                                Map.entry("name", name), Map.entry("baseModelId", 1L),
                                Map.entry("datasetId", 2L), Map.entry("method", "lora"),
                                Map.entry("description", "wizard-desc"),
                                Map.entry("tags", java.util.List.of("a", "b")),
                                Map.entry("baseModelVariant", "default"),
                                Map.entry("validationDatasetId", 2L),
                                Map.entry("testDatasetId", 2L),
                                Map.entry("outputName", "my-run"),
                                Map.entry("outputPath", "proj/run")))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.description").value("wizard-desc"))
                .andExpect(jsonPath("$.data.tags[0]").value("a"))
                .andExpect(jsonPath("$.data.baseModelVariant").value("default"))
                .andExpect(jsonPath("$.data.validationDatasetId").value(2))
                .andExpect(jsonPath("$.data.testDatasetId").value(2))
                .andExpect(jsonPath("$.data.outputName").value("my-run"))
                .andExpect(jsonPath("$.data.outputPath").value("proj/run"));

        // 旧请求（仅既有字段）→ 200，新字段为空（零回归）
        mockMvc.perform(post("/api/v1/training-jobs")
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("it-tj-old-" + UUID.randomUUID(), 1L, 2L)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.description").doesNotExist())
                .andExpect(jsonPath("$.data.baseModelVariant").doesNotExist())
                .andExpect(jsonPath("$.data.outputName").doesNotExist());
    }

    @Test
    @DisplayName("运行期设置更新：autoRetry/heartbeatSeconds 钳制，终态拒绝")
    void updateSettings() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/training-jobs")
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("it-tj-settings-" + UUID.randomUUID(), 1L, 2L)))
                .andExpect(status().isOk())
                .andReturn();
        long id = objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data").path("id").asLong();

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch(
                        "/api/v1/training-jobs/{id}/settings", id)
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"autoRetry\":false,\"heartbeatSeconds\":120}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.autoRetry").value(false))
                .andExpect(jsonPath("$.data.heartbeatSeconds").value(120));

        // 低于下限被钳制到 60
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch(
                        "/api/v1/training-jobs/{id}/settings", id)
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"heartbeatSeconds\":5}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.heartbeatSeconds").value(60));

        // 终态拒绝
        TrainingJob done = jobRepository.findById(id).orElseThrow();
        done.setStatus(JobStatus.SUCCEEDED);
        jobRepository.update(done);
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch(
                        "/api/v1/training-jobs/{id}/settings", id)
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"autoRetry\":true}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("静默超时策略只读接口与作业级覆盖")
    void heartbeatPolicyEndpoint() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/training-jobs")
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "it-hb-" + UUID.randomUUID(),
                                "baseModelId", 1L, "datasetId", 2L, "method", "lora",
                                "heartbeatSeconds", 120))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.heartbeatSeconds").value(120))
                .andReturn();
        long id = objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data").path("id").asLong();
        TrainingJob job = jobRepository.findById(id).orElseThrow();
        assertEquals(120, job.getHeartbeatSeconds());

        mockMvc.perform(get("/internal/training-jobs/heartbeat-policy").header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.heartbeatDefaultSeconds").exists())
                .andExpect(jsonPath("$.data.phases.default").exists())
                .andExpect(jsonPath("$.data.retryBaseSeconds").exists());
    }

    @Test
    @DisplayName("状态事件审计：转换写事件、重复不重复落库")
    void stateEventsRecorded() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/training-jobs")
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("it-tj-events-" + UUID.randomUUID(), 1L, 2L)))
                .andExpect(status().isOk())
                .andReturn();
        long id = objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data").path("id").asLong();
        TrainingJob job = jobRepository.findById(id).orElseThrow();
        job.setStatus(JobStatus.RUNNING);
        jobRepository.update(job);
        job.markFailed("boom: reason");
        jobRepository.update(job);
        jobRepository.update(job);   // 重复：同状态不应新增事件

        mockMvc.perform(get("/api/v1/training-jobs/{id}/events", id).header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.records.length()").value(2))
                .andExpect(jsonPath("$.data.records[0].fromState").value("pending"))
                .andExpect(jsonPath("$.data.records[0].toState").value("running"))
                .andExpect(jsonPath("$.data.records[0].reason").value("start"))
                .andExpect(jsonPath("$.data.records[1].toState").value("failed"))
                .andExpect(jsonPath("$.data.records[1].reason").value("boom"));

        // 重试 → FAILED→QUEUED，reason=retry
        mockMvc.perform(post("/api/v1/training-jobs/{id}/retry", id).header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/training-jobs/{id}/events", id).header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.records.length()").value(3))
                .andExpect(jsonPath("$.data.records[2].reason").value("retry"));
    }

    @Test
    @DisplayName("优先级调度排序与日志查询接口")
    void priorityOrderAndLogs() throws Exception {
        long low = createJob("it-pri-low-" + UUID.randomUUID(), 1);
        long high = createJob("it-pri-high-" + UUID.randomUUID(), 9);
        var pending = jobRepository.findByStatus(JobStatus.PENDING);
        int lowIdx = indexOf(pending, low);
        int highIdx = indexOf(pending, high);
        org.junit.jupiter.api.Assertions.assertTrue(highIdx >= 0 && lowIdx >= 0 && highIdx < lowIdx,
                "higher priority should be scheduled first");

        mockMvc.perform(get("/api/v1/training-jobs/{id}/logs", high).header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.records").isArray());
    }

    private long createJob(String name, int priority) throws Exception {
        MvcResult r = mockMvc.perform(post("/api/v1/training-jobs")
                        .header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", name, "baseModelId", 1L, "datasetId", 2L,
                                "method", "lora", "priority", priority))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(r.getResponse().getContentAsString()).path("data").path("id").asLong();
    }

    private int indexOf(java.util.List<TrainingJob> list, long id) {
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).getId() == id) {
                return i;
            }
        }
        return -1;
    }

    /** 构造创建请求体。 */
    private String body(String name, Long baseModelId, Long datasetId) throws Exception {
        return objectMapper.writeValueAsString(Map.of(
                "name", name,
                "baseModelId", baseModelId,
                "datasetId", datasetId,
                "method", "lora",
                "hyperparams", Map.of("lr", 0.0002, "epochs", 3)));
    }

    /** 假目录客户端：基模/数据集默认可用；8888 表示数据集不可用。 */
    @TestConfiguration
    static class FakeCatalogConfig {
        @Bean
        @Primary
        CatalogClient fakeCatalogClient() {
            return new CatalogClient() {
                @Override
                public CatalogItem requireBaseModel(Long id) {
                    return new CatalogItem("base_model", id, "qwen", "available",
                            "s3://maas-models/base-models/tenant-0/1/main/");
                }

                @Override
                public CatalogItem requireDataset(Long id) {
                    if (id == 8888L) {
                        return new CatalogItem("dataset", id, "ds", "created", null);
                    }
                    return new CatalogItem("dataset", id, "ds", "available",
                            "s3://maas-datasets/datasets/tenant-0/2/v1/data.jsonl");
                }

                @Override
                public CatalogItem requireDatasetSubset(Long datasetId, Long subsetId) {
                    if (subsetId == null) {
                        return null;
                    }
                    if (subsetId == 7777L) {
                        return new CatalogItem("subset", subsetId, "train", "defined", null);
                    }
                    return new CatalogItem("subset", subsetId, "train", "materialized",
                            "s3://maas-datasets/datasets/tenant-0/2/v1/subset-" + subsetId + "/");
                }

                @Override
                public TrainingSplit requireTrainingSplit(Long trainingVersionId, String split) {
                    return new TrainingSplit("s3://maas-datasets/datasets/tenant-0/2/v1/data/" + split + "/",
                            10L, "checksum");
                }

                @Override
                public TrainingLeakage requireTrainingLeakage(Long trainingVersionId) {
                    return new TrainingLeakage(0, 0);
                }

                @Override
                public CatalogItem requireVariant(Long baseModelId, String variant) {
                    if ("missing".equals(variant)) {
                        return null;
                    }
                    return new CatalogItem("variant", baseModelId, variant, "ready",
                            "s3://maas-models/base-models/tenant-0/1/main/" + variant + "/");
                }
            };
        }
    }
}
