package com.maas.eval.adapter.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.eval.domain.port.DatasetCatalogClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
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

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 金标集 Controller 集成测试。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@Transactional
@Testcontainers
class EvalSetControllerIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:15")
            .withDatabaseName("maas_eval").withUsername("maas").withPassword("maas");

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", EvalSetControllerIntegrationTest::jdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    private static String jdbcUrl() {
        String url = POSTGRES.getJdbcUrl();
        return url.contains("?") ? url + "&stringtype=unspecified&currentSchema=eval" : url + "?stringtype=unspecified&currentSchema=eval";
    }

    private static final String TENANT = "0";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockBean
    private DatasetCatalogClient datasetCatalogClient;

    @BeforeEach
    void stubDataset() {
        when(datasetCatalogClient.require(987654321L)).thenReturn(new DatasetCatalogClient.DatasetItem(
                987654321L, "public-golden", "available",
                "s3://maas-evals/finance.jsonl", "dataset-checksum", "golden", "allow"));
    }

    @Test
    @DisplayName("注册并查询金标集（Happy）")
    void registerAndQuery() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/eval-sets")
                        .header("X-Tenant-Id", TENANT).contentType(MediaType.APPLICATION_JSON)
                        .content(body("es-" + UUID.randomUUID(), 1)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.status").value("active"))
                .andExpect(jsonPath("$.data.version").value(1))
                .andReturn();
        long id = objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data").path("id").asLong();
        mockMvc.perform(get("/api/v1/eval-sets/{id}", id).header("X-Tenant-Id", TENANT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.datasetId").value(987654321))
                .andExpect(jsonPath("$.data.storageUri").value("s3://maas-evals/finance.jsonl"))
                .andExpect(jsonPath("$.data.checksum").value("dataset-checksum"));
    }

    @Test
    @DisplayName("重复注册同 code+version（Bad）")
    void duplicateRegister() throws Exception {
        String code = "es-dup-" + UUID.randomUUID();
        mockMvc.perform(post("/api/v1/eval-sets").header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON).content(body(code, 1)))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/eval-sets").header("X-Tenant-Id", TENANT)
                        .contentType(MediaType.APPLICATION_JSON).content(body(code, 1)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(40900));
    }

    private String body(String code, int version) throws Exception {
        return objectMapper.writeValueAsString(Map.of(
                "code", code, "name", "金融问答金标集", "taskType", "qa", "version", version,
                "rowCount", 10, "datasetId", 987654321L,
                "storageUri", "s3://maas-evals/finance.jsonl"));
    }
}
