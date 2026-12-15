/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.app.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.exception.BizException;
import com.maas.training.app.port.TrainerCatalog;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 训练配方渲染：配方选择、启动器前缀、config_templates 落盘与分布式环境。 */
class TrainerRecipeServiceTest {

    private static final String MANIFEST = """
            {"trainers":[
              {"id":"hf-peft-fsdp","launcher":"accelerate","methods":["sft","lora","qlora","dpo"],
               "inputs":{"model":{"formats":["safetensors"],"modalities":["text"]},
                         "dataset":{"formats":["jsonl"],"modalities":["text"]}},
               "images":{"amd":{"image":"img-hf"}},
               "launch":{"args_template":["--model-uri","{{model_uri}}","--backend","{{backend}}","--resume-from","{{resume_from}}"]},
               "checkpoint":{"resume":true},
               "resources":{"cpu":8,"memory_gib":32},
               "config_templates":{"plan.json":"{\\"stage\\":{{deepseek_zero_stage}}}"}},
              {"id":"deepspeed-zero3-nvidia","launcher":"deepspeed","methods":["full","lora"],
               "images":{"nvidia":{"image":"img-ds"}},
               "launch":{"args_template":["--deepspeed","{{deepspeed_config}}","--method","{{method}}"]},
               "config_templates":{"ds_config.json":"{\\"zero\\":3}"}},
              {"id":"llama-factory","launcher":"llamafactory","image_mode":"recipe",
               "images":{"nvidia":{"image":"img-lf"}},
               "launch":{"command":["llamafactory-cli","train"],"args_template":["{{config_path}}"]},
               "config_templates":{"llamafactory.yaml":"stage: {{method}}"}}
            ]}
            """;

    private TrainerRecipeService service(int nproc) throws Exception {
        return service(nproc, null);
    }

    private TrainerRecipeService service(int nproc, RuntimeImageService.Candidate candidate) throws Exception {
        JsonNode root = new ObjectMapper().readTree(MANIFEST);
        List<JsonNode> trainers = new ArrayList<>();
        root.path("trainers").forEach(trainers::add);
        TrainerCatalog catalog = () -> trainers;
        RuntimeImageService runtimeImages = mock(RuntimeImageService.class);
        when(runtimeImages.resolveForVendor(anyString(), anyString(), org.mockito.ArgumentMatchers.nullable(String.class))).thenReturn(candidate);
        return new TrainerRecipeService(catalog, runtimeImages, new ObjectMapper(), "amd", "minio:9000", "",
                "ak", "sk", "/work", 2, nproc, true, "http://qos", 300, 40, 600, 60, false, 15);
    }

    @Test
    void runtimeImagePreferredWhenAvailable() throws Exception {
        var candidate = new RuntimeImageService.Candidate("maas/model-trainer:amd-0.2.4", "amd",
                "standard", "static", true, false);
        Map<String, Object> spec = service(0, candidate).buildSpec("lora", "s3://m", "s3://d", "s3://o",
                null, 2, null, "hf-peft-fsdp", null, "amd", null, "99", 0);
        assertEquals("maas/model-trainer:amd-0.2.4", spec.get("image"));
        assertEquals("runtime-images", spec.get("imageSource"));
    }

    @Test
    void fallbackToRecipeWhenRuntimeUnavailable() throws Exception {
        var candidate = new RuntimeImageService.Candidate("maas/model-trainer:amd-0.2.4", "amd",
                "standard", "static", false, false);
        Map<String, Object> spec = service(0, candidate).buildSpec("lora", "s3://m", "s3://d", "s3://o",
                null, 2, null, "hf-peft-fsdp", null, "amd", null, "99", 0);
        assertEquals("img-hf", spec.get("image"));
        assertEquals("recipe", spec.get("imageSource"));
    }

    @Test
    void recipeImageWinsWhenImageModeRecipe() throws Exception {
        var candidate = new RuntimeImageService.Candidate("maas/model-trainer:amd-0.2.4", "amd",
                "standard", "static", true, false);
        Map<String, Object> spec = service(0, candidate).buildSpec("lora", "s3://m", "s3://d", "s3://o",
                null, 2, null, "llama-factory", null, "amd", null, "99", 0);
        assertEquals("img-lf", spec.get("image"));
        assertEquals("recipe", spec.get("imageSource"));
    }

    @Test
    void explicitTrainerIdSelectsDeepspeedWithLauncherPrefix() throws Exception {
        Map<String, Object> spec = service(0).buildSpec("lora", "s3://m", "s3://d", "s3://o",
                null, 2, null, "deepspeed-zero3-nvidia", null, "", null, "99", 0);
        List<?> command = (List<?>) spec.get("command");
        assertEquals(List.of("deepspeed", "--num_gpus", "2"), command.subList(0, 3));
        assertEquals("img-ds", spec.get("image"));
        Map<?, ?> env = (Map<?, ?>) spec.get("env");
        assertEquals("127.0.0.1", env.get("MASTER_ADDR"));
        assertEquals("nccl", env.get("MAAS_DIST_BACKEND"));
        assertEquals("-m", command.get(3));
        assertTrue(env.get("MAAS_JOB_CONFIG_FILES").toString().contains("ds_config.json"));
    }

    @Test
    void backendOverrideRendersIntoCommand() throws Exception {
        Map<String, Object> spec = service(0).buildSpec("lora", "s3://m", "s3://d", "s3://o",
                null, 2, null, "hf-peft-fsdp", null, "", null, "99", 0, null, null, null, "gpu");
        List<?> command = (List<?>) spec.get("command");
        int i = command.indexOf("--backend");
        assertEquals("gpu", command.get(i + 1));
    }

    @Test
    void backendDefaultsFromGpuCountWhenNotOverridden() throws Exception {
        Map<String, Object> gpuSpec = service(0).buildSpec("lora", "s3://m", "s3://d", "s3://o",
                null, 2, null, "hf-peft-fsdp", null, "", null, "99", 0, null, null, null, null);
        List<?> gpuCmd = (List<?>) gpuSpec.get("command");
        assertEquals("auto", gpuCmd.get(gpuCmd.indexOf("--backend") + 1));

        Map<String, Object> cpuSpec = service(0).buildSpec("lora", "s3://m", "s3://d", "s3://o",
                null, 0, null, "hf-peft-fsdp", null, "", null, "99", 0, null, null, null, null);
        List<?> cpuCmd = (List<?>) cpuSpec.get("command");
        assertEquals("cpu", cpuCmd.get(cpuCmd.indexOf("--backend") + 1));
    }

    @Test
    void explicitTrainerRejectsUnsupportedMethod() {
        assertThrows(BizException.class, () -> service(0).buildSpec("awq", "s3://m", "s3://d", "s3://o",
                null, 1, null, "hf-peft-fsdp", null, "", null, "1", 0));
    }

    @Test
    void capabilityMatchingRejectsUnsupportedModality() throws Exception {
        JsonNode trainer = new ObjectMapper().readTree(MANIFEST).path("trainers").get(0);
        TrainerRecipeService svc = service(0);
        svc.assertCapabilitySupported(trainer, "lora", "text", java.util.List.of("text"));   // ok
        assertThrows(BizException.class,
                () -> svc.assertCapabilitySupported(trainer, "lora", "audio", java.util.List.of("text")));
        assertThrows(BizException.class,
                () -> svc.assertCapabilitySupported(trainer, "lora", "text", java.util.List.of("audio")));
    }

    @Test
    void fullMethodMapsToSftSupported() throws Exception {
        Map<String, Object> spec = service(0).buildSpec("full", "s3://m", "s3://d", "s3://o",
                null, 1, null, "hf-peft-fsdp", null, "", null, "1", 0);
        assertEquals("img-hf", spec.get("image"));
    }

    @Test
    void unknownTrainerIdThrows() throws Exception {
        assertThrows(BizException.class, () -> service(0).buildSpec("lora", "s3://m", "s3://d", "s3://o",
                null, 1, null, "no-such-recipe", null, "", null, "1", 0));
    }

    @Test
    void methodFallbackSingleProcessUsesDefaultEntry() throws Exception {
        Map<String, Object> spec = service(0).buildSpec("lora", "s3://m", "s3://d", "s3://o",
                null, 1, null, null, "latest", "", null, "1", 0);
        List<?> command = (List<?>) spec.get("command");
        assertEquals(List.of("python", "-m", "model_trainer.job"), command.subList(0, 3));
        Map<?, ?> env = (Map<?, ?>) spec.get("env");
        assertFalse(env.containsKey("MASTER_ADDR"));
        assertEquals(8, ((Map<?, ?>) spec.get("resources")).get("cpu"));
        assertTrue(command.contains("--resume-from"));
        assertEquals("latest", command.get(command.size() - 1));
    }

    @Test
    void validationAndTestUrisInjectedAsEnv() throws Exception {
        Map<String, Object> spec = service(0).buildSpec("lora", "s3://m", "s3://d", "s3://o",
                null, 1, null, "hf-peft-fsdp", null, "", null, "1", 0, null,
                "s3://val", "s3://test");
        Map<?, ?> env = (Map<?, ?>) spec.get("env");
        assertEquals("s3://val", env.get("MAAS_VALIDATION_URI"));
        assertEquals("s3://test", env.get("MAAS_TEST_URI"));
    }

    @Test
    void blankValidationAndTestUrisOmittedFromEnv() throws Exception {
        Map<String, Object> spec = service(0).buildSpec("lora", "s3://m", "s3://d", "s3://o",
                null, 1, null, "hf-peft-fsdp", null, "", null, "1", 0, null, null, "");
        Map<?, ?> env = (Map<?, ?>) spec.get("env");
        assertFalse(env.containsKey("MAAS_VALIDATION_URI"));
        assertFalse(env.containsKey("MAAS_TEST_URI"));
    }

    @Test
    void llamaFactoryUsesThirdPartyCommandAndConfigPath() throws Exception {
        Map<String, Object> spec = service(0).buildSpec("sft", "s3://m", "s3://d", "s3://o",
                null, 1, null, "llama-factory", null, "", null, "7", 0);
        List<?> command = (List<?>) spec.get("command");
        assertEquals("llamafactory-cli", command.get(0));
        assertEquals("train", command.get(1));
        assertTrue(command.get(2).toString().endsWith("llamafactory.yaml"));
    }

    @Test
    void nprocOverrideForcesTorchrunPrefix() throws Exception {
        Map<String, Object> spec = service(3).buildSpec("lora", "s3://m", "s3://d", "s3://o",
                null, 0, null, null, null, "", null, "1", 0);
        List<?> command = (List<?>) spec.get("command");
        assertEquals(List.of("torchrun", "--standalone", "--nproc_per_node", "3"), command.subList(0, 4));
        assertEquals(List.of("-m", "model_trainer.job"), command.subList(4, 6));
        Map<?, ?> env = (Map<?, ?>) spec.get("env");
        assertEquals("gloo", env.get("MAAS_DIST_BACKEND"));
    }

    @Test
    void multiNodeCommandAndEnv() throws Exception {
        Map<String, Object> spec = service(0).buildSpec("lora", "s3://m", "s3://d", "s3://o",
                null, 1, new TrainerRecipeService.MultiNode(2, 1, "10.0.0.5", 29500),
                "hf-peft-fsdp", "latest", "", null, "1", 0);
        List<?> command = (List<?>) spec.get("command");
        assertEquals(List.of("torchrun", "--nnodes", "2", "--node_rank", "1",
                "--nproc_per_node", "1", "--master_addr", "10.0.0.5", "--master_port", "29500"),
                command.subList(0, 11));
        Map<?, ?> env = (Map<?, ?>) spec.get("env");
        assertEquals("10.0.0.5", env.get("MASTER_ADDR"));
        assertEquals("2", env.get("WORLD_SIZE"));
        assertEquals("1", env.get("NODE_RANK"));
        assertEquals("nccl", env.get("MAAS_DIST_BACKEND"));
    }
}
