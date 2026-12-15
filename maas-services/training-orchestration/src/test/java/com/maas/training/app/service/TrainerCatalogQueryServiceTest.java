/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.app.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.training.adapter.web.dto.TrainerRecipeResponse;
import com.maas.training.app.port.TrainerCatalog;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** 配方能力聚合：由 trainers.yaml 既有字段派生，避免重复维护。 */
class TrainerCatalogQueryServiceTest {

    private static final String TRAINER = """
            {"id":"x","methods":["lora","sft"],"parallelism":["none"],"precision":["bf16"],
             "inputs":{"model":{"formats":["safetensors","pytorch"]},"dataset":{"formats":["jsonl"]}},
             "requirements":{"vendor":["nvidia","cpu"]},
             "control":{"level":"L3","cancel":true,"pause":true,"saveCheckpoint":true,
                        "periodicCheckpoint":true,"resume":true,"dynamicLr":true}}
            """;

    @Test
    void capabilitiesAggregatedFromExistingFields() throws Exception {
        JsonNode node = new ObjectMapper().readTree(TRAINER);
        TrainerCatalog catalog = () -> List.of(node);
        TrainerCatalogQueryService service = new TrainerCatalogQueryService(catalog, new ObjectMapper());

        TrainerRecipeResponse r = service.list().get(0);
        Map<String, Object> caps = r.capabilities();
        assertEquals(List.of("lora", "sft"), caps.get("methods"));
        assertEquals(List.of("nvidia", "cpu"), caps.get("accelerators"));
        assertEquals(List.of("safetensors", "pytorch"), caps.get("modelFormats"));
        assertEquals(List.of("jsonl"), caps.get("dataFormats"));
        assertEquals(List.of("cpu", "gpu"), caps.get("backends"));
        @SuppressWarnings("unchecked")
        Map<String, Object> control = (Map<String, Object>) caps.get("control");
        assertEquals("L3", control.get("level"));
        assertEquals(true, control.get("pause"));
        assertEquals(true, control.get("resume"));
    }
}
