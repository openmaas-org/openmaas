/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.app.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.training.app.port.TrainerCatalog;
import com.maas.training.app.support.PlaceholderRenderer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 训练配方渲染（P3）：按 trainers.yaml 选择配方与后端镜像，渲染 command/env/config，产出作业 spec。
 *
 * <p>分层：app/service。支持：</p>
 * <ul>
 *   <li>配方选择：显式 {@code trainerId} 优先，未指定按 method 映射；</li>
 *   <li>并行启动器：{@code torchrun}/加速/deepspeed 前缀（{@code nprocPerNode>1}）；</li>
 *   <li>{@code config_templates} 渲染为文件，经 env 下发由作业入口落盘（跨节点无需共享文件系统）。</li>
 * </ul>
 */
@Service
public class TrainerRecipeService {

    private static final Logger log = LoggerFactory.getLogger(TrainerRecipeService.class);

    private final TrainerCatalog trainerCatalog;
    private final RuntimeImageService runtimeImageService;
    private final String backend;
    private final String minioEndpoint;
    private final String minioAccessKey;
    private final String minioSecretKey;
    private final String trainWorkDir;
    private final int maxSamples;
    private final int nprocPerNode;
    private final boolean qosEnabled;
    private final String qosUri;
    private final int qosAdmissionMaxWaitS;
    private final int qosPriority;
    private final int qosTtlS;
    private final int qosHeartbeatS;
    private final boolean qosPreemptEnabled;
    private final int qosPreemptMinDemandS;
    private final ObjectMapper objectMapper;

    public TrainerRecipeService(
            TrainerCatalog trainerCatalog,
            RuntimeImageService runtimeImageService,
            ObjectMapper objectMapper,
            @Value("${maas.training.trainer-backend:amd}") String backend,
            @Value("${MINIO_ENDPOINT:}") String minioEndpoint,
            @Value("${maas.training.job-minio-endpoint:}") String jobMinioEndpoint,
            @Value("${MINIO_ACCESS_KEY:}") String minioAccessKey,
            @Value("${MINIO_SECRET_KEY:}") String minioSecretKey,
            @Value("${maas.training.work-dir:/tmp/maas-train}") String trainWorkDir,
            @Value("${maas.training.max-samples:0}") int maxSamples,
            @Value("${maas.training.nproc-per-node:0}") int nprocPerNode,
            @Value("${maas.training.qos.enabled:true}") boolean qosEnabled,
            @Value("${maas.training.qos.uri:http://maas-gateway:8080}") String qosUri,
            @Value("${maas.training.qos.admission-max-wait-s:300}") int qosAdmissionMaxWaitS,
            @Value("${maas.training.qos.priority:40}") int qosPriority,
            @Value("${maas.training.qos.ttl-s:600}") int qosTtlS,
            @Value("${maas.training.qos.heartbeat-s:60}") int qosHeartbeatS,
            @Value("${maas.training.qos.preempt-enabled:false}") boolean qosPreemptEnabled,
            @Value("${maas.training.qos.preempt-min-demand-s:15}") int qosPreemptMinDemandS) {
        this.trainerCatalog = trainerCatalog;
        this.runtimeImageService = runtimeImageService;
        this.objectMapper = objectMapper;
        this.backend = backend;
        this.minioEndpoint = jobMinioEndpoint == null || jobMinioEndpoint.isBlank() ? minioEndpoint : jobMinioEndpoint;
        this.minioAccessKey = minioAccessKey;
        this.minioSecretKey = minioSecretKey;
        this.trainWorkDir = trainWorkDir;
        this.maxSamples = maxSamples;
        this.nprocPerNode = nprocPerNode;
        this.qosEnabled = qosEnabled;
        this.qosUri = qosUri;
        this.qosAdmissionMaxWaitS = qosAdmissionMaxWaitS;
        this.qosPriority = qosPriority;
        this.qosTtlS = qosTtlS;
        this.qosHeartbeatS = qosHeartbeatS;
        this.qosPreemptEnabled = qosPreemptEnabled;
        this.qosPreemptMinDemandS = qosPreemptMinDemandS;
    }

    /**
     * 渲染作业 spec。
     *
     * @param method     训练方法（lora/sft/awq…）
     * @param modelUri   基模 URI
     * @param datasetUri 数据集 URI
     * @param outputUri  产物前缀
     * @param configJson 超参 JSON
     * @param gpuCount   GPU 数
     * @param nodeCount  节点数
     * @param trainerId  配方 ID（可空）
     * @param resumeFrom 续跑来源（latest/s3 uri/本地；可空）
     * @param jobId      任务 ID（用于 config 路径隔离）
     * @param tenantId   租户 ID
     * @return spec（image/tag/command/env/resources）
     */
    public Map<String, Object> buildSpec(String method, String modelUri, String datasetUri,
                                         String outputUri, String configJson, int gpuCount,
                                         MultiNode multiNode, String trainerId, String resumeFrom,
                                         String vendor, String imageOverride,
                                         String jobId, long tenantId) {
        return buildSpec(method, modelUri, datasetUri, outputUri, configJson, gpuCount, multiNode, trainerId,
                resumeFrom, vendor, imageOverride, jobId, tenantId, null);
    }

    /** 渲染作业 spec（可指定节点架构，用于运行时镜像按架构强校验）。 */
    public Map<String, Object> buildSpec(String method, String modelUri, String datasetUri,
                                         String outputUri, String configJson, int gpuCount,
                                         MultiNode multiNode, String trainerId, String resumeFrom,
                                         String vendor, String imageOverride,
                                         String jobId, long tenantId, String arch) {
        return buildSpec(method, modelUri, datasetUri, outputUri, configJson, gpuCount, multiNode, trainerId,
                resumeFrom, vendor, imageOverride, jobId, tenantId, arch, null, null);
    }

    /**
     * 渲染作业 spec（含验证/测试集 URI，供容器化一次性作业命令行传递）。
     *
     * @param validationUri 验证集 URI（可空）
     * @param testUri       测试集 URI（可空）
     */
    public Map<String, Object> buildSpec(String method, String modelUri, String datasetUri,
                                         String outputUri, String configJson, int gpuCount,
                                         MultiNode multiNode, String trainerId, String resumeFrom,
                                         String vendor, String imageOverride,
                                         String jobId, long tenantId, String arch,
                                         String validationUri, String testUri) {
        return buildSpec(method, modelUri, datasetUri, outputUri, configJson, gpuCount, multiNode, trainerId,
                resumeFrom, vendor, imageOverride, jobId, tenantId, arch, validationUri, testUri, null);
    }

    /** 同上，另可覆盖训练后端（backend；空=按 gpuCount 推导）。 */
    public Map<String, Object> buildSpec(String method, String modelUri, String datasetUri,
                                         String outputUri, String configJson, int gpuCount,
                                         MultiNode multiNode, String trainerId, String resumeFrom,
                                         String vendor, String imageOverride,
                                         String jobId, long tenantId, String arch,
                                         String validationUri, String testUri, String backend) {
        JsonNode trainer = pick(method, trainerId);
        String image;
        String imageSource;
        if (imageOverride != null && !imageOverride.isBlank()) {
            image = imageOverride.trim();
            imageSource = "override";
        } else {
            Resolved resolved = resolveImageTag(trainer, vendor, arch);
            image = resolved.image();
            imageSource = resolved.source();
        }
        log.info("[TRAIN IMAGE] trainer={} vendor={} arch={} image={} source={}",
                trainer.path("id").asText(), vendor, arch, image, imageSource);

        Map<String, String> vars = buildVars(method, modelUri, datasetUri, outputUri, configJson, gpuCount, backend);
        vars.put("validation_uri", validationUri == null ? "" : validationUri);
        vars.put("test_uri", testUri == null ? "" : testUri);
        vars.put("resume_from", resolveResume(trainer, resumeFrom));
        Map<String, String> configFiles = renderConfigTemplates(trainer, vars, jobId);
        int nproc = nprocPerNode > 0 ? nprocPerNode : Math.max(1, gpuCount);
        vars.put("nproc_per_node", String.valueOf(nproc));
        Map<String, String> env = buildEnv(trainer, vars, jobId, configFiles, gpuCount,
                nproc, multiNode, tenantId);
        List<String> command = buildCommand(trainer, vars, nproc, multiNode);

        Map<String, Object> spec = new LinkedHashMap<>();
        spec.put("image", image);
        spec.put("imageSource", imageSource);
        spec.put("tag", "");
        spec.put("command", command);
        spec.put("env", env);
        spec.put("resources", buildResources(trainer, gpuCount));
        return spec;
    }

    /** 续跑来源：仅当配方 {@code checkpoint.resume=true} 且提供来源时生效。 */
    private String resolveResume(JsonNode trainer, String resumeFrom) {
        boolean canResume = trainer.path("checkpoint").path("resume").asBoolean(false);
        if (!canResume || resumeFrom == null || resumeFrom.isBlank()) {
            return "";
        }
        return resumeFrom;
    }

    /** 渲染模板变量（含 configJson 覆盖与常用默认值）。 */
    private Map<String, String> buildVars(String method, String modelUri, String datasetUri,
                                          String outputUri, String configJson, int gpuCount,
                                          String backendOverride) {
        Map<String, String> vars = new HashMap<>();
        vars.put("model_uri", modelUri);
        vars.put("dataset_uri", datasetUri);
        vars.put("output_uri", outputUri);
        vars.put("method", method == null ? "lora" : method);
        boolean backendSet = backendOverride != null && !backendOverride.isBlank();
        vars.put("backend", backendSet ? backendOverride.trim() : (gpuCount > 0 ? "auto" : "cpu"));
        vars.put("precision", gpuCount > 0 ? "bf16" : "fp32");
        vars.put("mixed_precision", gpuCount > 0 ? "bf16" : "no");
        vars.put("config_json", configJson == null || configJson.isBlank() ? "{}" : configJson);
        vars.put("model_path", modelUri);
        vars.put("dataset_path", datasetUri);
        vars.put("output_path", outputUri);
        // 模板常用默认值（可被 configJson 覆盖）
        vars.put("fsdp_sharding", "FULL_SHARD");
        vars.put("deepseek_zero_stage", "2");
        vars.put("batch_size", "1");
        vars.put("learning_rate", "2e-4");
        vars.put("epochs", "3");
        vars.put("quant_scheme", "AWQ");
        vars.put("eval_tasks", "");
        if (configJson != null && !configJson.isBlank()) {
            try {
                JsonNode cfg = objectMapper.readTree(configJson);
                Iterator<Map.Entry<String, JsonNode>> it = cfg.fields();
                while (it.hasNext()) {
                    Map.Entry<String, JsonNode> e = it.next();
                    JsonNode v = e.getValue();
                    if (v != null && (v.isValueNode())) {
                        vars.put(e.getKey(), v.asText());
                    }
                }
            } catch (JsonProcessingException ignored) {
                // 非法超参由入口兜底，这里忽略
            }
        }
        return vars;
    }

    /** 渲染 config_templates 为待落盘文件；返回文件名→内容。 */
    private Map<String, String> renderConfigTemplates(JsonNode trainer, Map<String, String> vars, String jobId) {
        Map<String, String> files = new LinkedHashMap<>();
        JsonNode templates = trainer.path("config_templates");
        String configDir = trainWorkDir + "/config/" + jobId;
        String firstPath = "";
        String dsPath = "";
        if (templates.isObject()) {
            Iterator<Map.Entry<String, JsonNode>> it = templates.fields();
            while (it.hasNext()) {
                Map.Entry<String, JsonNode> e = it.next();
                String rendered = PlaceholderRenderer.render(e.getValue().asText(), vars);
                files.put(e.getKey(), rendered);
                String path = configDir + "/" + e.getKey();
                if (firstPath.isEmpty()) {
                    firstPath = path;
                }
                if (e.getKey().contains("ds_config")) {
                    dsPath = path;
                }
            }
        }
        vars.put("config_path", firstPath);
        vars.put("deepspeed_config", dsPath);
        vars.put("config_dir", configDir);
        return files;
    }

    /** 组装作业环境变量（MinIO/租户/配置/分布式）。 */
    private Map<String, String> buildEnv(JsonNode trainer, Map<String, String> vars, String jobId,
                                         Map<String, String> configFiles, int gpuCount, int nproc,
                                         MultiNode multiNode, long tenantId) {
        Map<String, String> env = new LinkedHashMap<>();
        env.put("MAAS_MINIO_ENDPOINT", stripScheme(minioEndpoint));
        env.put("MAAS_MINIO_ACCESS_KEY", minioAccessKey);
        env.put("MAAS_MINIO_SECRET_KEY", minioSecretKey);
        env.put("MAAS_MINIO_SECURE", "false");
        env.put("MAAS_TRAIN_WORK_DIR", trainWorkDir);
        env.put("MAAS_TRAIN_MAX_SAMPLES", String.valueOf(maxSamples));
        env.put("MAAS_TENANT_ID", String.valueOf(tenantId));
        env.put("MAAS_DRY_RUN", "false");
        env.put("MAAS_TRAINER_ID", trainer.path("id").asText(""));
        env.put("MAAS_JOB_CONFIG_DIR", vars.getOrDefault("config_dir", trainWorkDir + "/config/" + jobId));
        env.put("MAAS_JOB_CONFIG_FILES", writeJson(configFiles));
        env.put("MAAS_QOS_ENABLED", String.valueOf(qosEnabled));
        env.put("MAAS_QOS_URI", qosUri);
        env.put("MAAS_QOS_ADMISSION_MAX_WAIT_S", String.valueOf(qosAdmissionMaxWaitS));
        env.put("MAAS_QOS_PRIORITY", String.valueOf(qosPriority));
        env.put("MAAS_QOS_TTL_S", String.valueOf(qosTtlS));
        env.put("MAAS_QOS_HEARTBEAT_S", String.valueOf(qosHeartbeatS));
        env.put("MAAS_QOS_PREEMPT_ENABLED", String.valueOf(qosPreemptEnabled));
        env.put("MAAS_QOS_PREEMPT_MIN_DEMAND_S", String.valueOf(qosPreemptMinDemandS));
        // 验证/测试集经环境变量透传（旧镜像忽略未知 env，无需同步升级；job.py 读取）
        String validationUri = vars.getOrDefault("validation_uri", "");
        if (!validationUri.isBlank()) {
            env.put("MAAS_VALIDATION_URI", validationUri);
        }
        String testUri = vars.getOrDefault("test_uri", "");
        if (!testUri.isBlank()) {
            env.put("MAAS_TEST_URI", testUri);
        }
        if (multiNode != null) {
            env.put("MASTER_ADDR", multiNode.masterAddr());
            env.put("MASTER_PORT", String.valueOf(multiNode.masterPort()));
            env.put("WORLD_SIZE", String.valueOf(multiNode.nodes() * nproc));
            env.put("NODE_RANK", String.valueOf(multiNode.rank()));
            env.put("MAAS_DIST_BACKEND", gpuCount > 0 ? "nccl" : "gloo");
        } else if (nproc > 1) {
            env.put("MASTER_ADDR", "127.0.0.1");
            env.put("MASTER_PORT", "29500");
            env.put("MAAS_DIST_BACKEND", gpuCount > 0 ? "nccl" : "gloo");
        }
        // 配方 launch.env_template 渲染合并
        JsonNode envTemplate = trainer.path("launch").path("env_template");
        if (envTemplate.isObject()) {
            Iterator<Map.Entry<String, JsonNode>> it = envTemplate.fields();
            while (it.hasNext()) {
                Map.Entry<String, JsonNode> e = it.next();
                env.put(e.getKey(), PlaceholderRenderer.render(e.getValue().asText(), vars));
            }
        }
        return env;
    }

    /** 组装启动命令（启动器前缀 + 入口 + 渲染参数）。 */
    private List<String> buildCommand(JsonNode trainer, Map<String, String> vars, int nproc, MultiNode multiNode) {
        JsonNode launch = trainer.path("launch");
        List<String> command = new ArrayList<>();
        if (multiNode != null) {
            command.addAll(List.of("torchrun", "--nnodes", String.valueOf(multiNode.nodes()),
                    "--node_rank", String.valueOf(multiNode.rank()), "--nproc_per_node", String.valueOf(nproc),
                    "--master_addr", multiNode.masterAddr(), "--master_port", String.valueOf(multiNode.masterPort())));
        } else if (nproc > 1) {
            command.addAll(launcherPrefix(trainer.path("launcher").asText(""), nproc));
        }
        JsonNode entry = launch.path("command");
        boolean defaultEntry = !(entry.isArray() && !entry.isEmpty());
        if (!defaultEntry) {
            entry.forEach(a -> command.add(a.asText()));
        } else if (nproc > 1 || multiNode != null) {
            command.add("-m");            // torchrun/accelerate/deepspeed 直接以模块为入口
            command.add("model_trainer.job");
        } else {
            command.add("python");
            command.add("-m");
            command.add("model_trainer.job");
        }
        launch.path("args_template").forEach(a -> command.add(PlaceholderRenderer.render(a.asText(), vars)));
        // 续训来源：统一追加（配方模板无需逐个声明 --resume-from）
        String resumeFrom = vars.getOrDefault("resume_from", "");
        if (!resumeFrom.isBlank() && !command.contains("--resume-from")) {
            command.add("--resume-from");
            command.add(resumeFrom);
        }
        return command;
    }

    /** 多机编排信息（nodes/rank/rendezvous）。 */
    public record MultiNode(int nodes, int rank, String masterAddr, int masterPort) {
    }

    /**
     * 按配方 launcher 生成单节点多进程前缀。
     *
     * <p>自有入口（python -m model_trainer.job）用 torchrun（可靠注入 RANK/WORLD_SIZE/LOCAL_RANK）；
     * DeepSpeed 配方保留 deepspeed 启动器（ZeRO，NVIDIA）。</p>
     */
    private List<String> launcherPrefix(String launcher, int nproc) {
        String n = String.valueOf(nproc);
        return switch (launcher == null ? "" : launcher) {
            case "deepspeed" -> List.of("deepspeed", "--num_gpus", n);
            default -> List.of("torchrun", "--standalone", "--nproc_per_node", n);
        };
    }

    /** 资源声明（gpuCount + 配方 cpu/memory）。 */
    private Map<String, Object> buildResources(JsonNode trainer, int gpuCount) {
        Map<String, Object> resources = new LinkedHashMap<>();
        resources.put("gpuCount", gpuCount);
        JsonNode r = trainer.path("resources");
        if (r.hasNonNull("cpu")) {
            resources.put("cpu", r.path("cpu").asInt());
        }
        if (r.hasNonNull("memory_gib")) {
            resources.put("memory", r.path("memory_gib").asInt() * 1024);   // docker mem_limit 单位为 MiB
        }
        return resources;
    }

    /**
     * 配方资源声明（准入用）。
     *
     * @param method    训练方法
     * @param trainerId 配方 ID（可空）
     * @param gpuCount  GPU 数
     * @return 包含 gpuCount/cpu（核）/memory（MiB）的资源 Map
     */
    public Map<String, Object> resourcesOf(String method, String trainerId, int gpuCount) {
        return buildResources(pick(method, trainerId), gpuCount);
    }

    /** 序列化 config 文件映射。 */
    private String writeJson(Map<String, String> files) {
        try {
            return objectMapper.writeValueAsString(files);
        } catch (JsonProcessingException ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, "训练配置模板序列化失败: " + ex.getMessage());
        }
    }

    /** 镜像解析结果。 */
    public record ImageResolution(String image, String vendor, String reason) {
    }

    /**
     * 解析运行时镜像（按节点 vendor；用于创建预览）。
     *
     * @param method    方法
     * @param trainerId 配方（可空）
     * @param vendor    节点厂商（可空→全局默认）
     * @return 解析结果
     */
    public ImageResolution resolveImage(String method, String trainerId, String vendor) {
        return resolveImage(method, trainerId, vendor, null);
    }

    /** 解析运行时镜像（可指定目标架构）。 */
    public ImageResolution resolveImage(String method, String trainerId, String vendor, String arch) {
        JsonNode trainer = pick(method, trainerId);
        String v = vendor == null ? "" : vendor;
        try {
            Resolved resolved = resolveImageTag(trainer, v, arch);
            return new ImageResolution(resolved.image(), v, resolved.source());
        } catch (BizException ex) {
            return new ImageResolution(null, v, ex.getMessage());
        }
    }

    /** 镜像解析结果（含来源）。 */
    private record Resolved(String image, String source) {
    }

    /**
     * 解析运行时镜像：优先 trainers.yaml {@code runtime_images}（registry 可达）→ 回退配方镜像。
     *
     * @param trainer 配方节点
     * @param vendor  节点厂商（可空→全局 backend）
     * @return 镜像与来源（runtime-images/recipe）
     */
    private Resolved resolveImageTag(JsonNode trainer, String vendor) {
        return resolveImageTag(trainer, vendor, null);
    }

    private Resolved resolveImageTag(JsonNode trainer, String vendor, String arch) {
        String v = vendorKey(vendor);
        boolean preferRecipe = "recipe".equalsIgnoreCase(trainer.path("image_mode").asText());
        if (!preferRecipe) {
            try {
                RuntimeImageService.Candidate candidate = runtimeImageService.resolveForVendor(v, "standard", arch);
                if (candidate != null && candidate.available()) {
                    return new Resolved(candidate.image(),
                            candidate.emulated() ? "runtime-images-emulated" : "runtime-images");
                }
                if (candidate != null) {
                    log.warn("[TRAIN IMAGE] runtime image unavailable vendor={} image={}; fallback to recipe",
                            v, candidate.image());
                }
            } catch (Exception ex) {  // noqa: BLE001
                log.warn("[TRAIN IMAGE] runtime image resolve failed vendor={}: {}", v, ex.getMessage());
            }
        }
        String fallback = recipeImageTag(trainer, vendor);
        if (arch != null && !arch.isBlank()) {
            Boolean ok = runtimeImageService.archCheck(fallback, arch);
            if (Boolean.FALSE.equals(ok)) {
                if (runtimeImageService.archFallbackAllowed(arch, fallback)) {
                    log.warn("[TRAIN IMAGE] arch fallback (emulated) arch={} image={}", arch, fallback);
                    return new Resolved(fallback, "recipe-emulated");
                }
                throw new BizException(ErrorCode.INVALID_PARAM,
                        "无架构兼容的运行时镜像（arch=" + arch + "，回退镜像不匹配）：" + fallback);
            }
        }
        return new Resolved(fallback, "recipe");
    }

    /** 厂商归一化（rocm→amd / cuda→nvidia / cann→huawei / xpu→intel；空→全局 backend）。 */
    private String vendorKey(String vendor) {
        String v = (vendor == null || vendor.isBlank()) ? backend : vendor;
        v = v == null ? "" : v.trim().toLowerCase();
        return switch (v) {
            case "rocm" -> "amd";
            case "cuda" -> "nvidia";
            case "cann" -> "huawei";
            case "xpu" -> "intel";
            default -> v.isBlank() ? "cpu" : v;
        };
    }

    /** 配方镜像标签回退：指定 vendor → 全局 backend → cpu → 首个。 */
    private String recipeImageTag(JsonNode trainer, String vendor) {
        JsonNode images = trainer.path("images");
        String key = vendor == null || vendor.isBlank() ? backend : vendor;
        JsonNode imageNode = images.path(key);
        if (!imageNode.hasNonNull("image")) {
            imageNode = images.path("cpu");
        }
        if (!imageNode.hasNonNull("image")) {
            var it = images.fields();
            if (it.hasNext()) {
                imageNode = it.next().getValue();
            }
        }
        if (!imageNode.hasNonNull("image")) {
            throw new BizException(ErrorCode.INVALID_PARAM, "训练配方无可用镜像: " + trainer.path("id").asText());
        }
        return imageNode.path("image").asText();
    }

    /**
     * 选配方：显式 trainerId 优先（不存在报错）；否则按 method 映射兜底。
     *
     * @param method    训练方法
     * @param trainerId 配方 ID（可空）
     * @return 配方节点
     */
    private JsonNode pick(String method, String trainerId) {
        List<JsonNode> all = trainerCatalog.trainers();
        if (all.isEmpty()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "训练配方清单为空（trainers.yaml）");
        }
        JsonNode chosen;
        if (trainerId != null && !trainerId.isBlank()) {
            chosen = findById(all, trainerId);
            if (chosen == null) {
                throw new BizException(ErrorCode.INVALID_PARAM, "训练配方不存在: " + trainerId);
            }
        } else {
            chosen = findById(all, deriveTrainerId(method));
            if (chosen == null) {
                chosen = all.get(0);
            }
        }
        assertMethodSupported(chosen, method);
        return chosen;
    }

    /**
     * 作业能力门控（方法 + 模态）：派发前调用；不匹配抛 40000。
     *
     * @param method           训练方法
     * @param trainerId        配方 ID（可空）
     * @param modelModality    基模模态（可空）
     * @param datasetModalities 数据集模态（可空）
     */
    public void assertJobCapability(String method, String trainerId,
                                    String modelModality, List<String> datasetModalities) {
        JsonNode trainer = pick(method, trainerId);
        assertCapabilitySupported(trainer, method, modelModality, datasetModalities);
    }

    /** 按 method 推导默认配方 ID。 */
    private String deriveTrainerId(String method) {
        String m = method == null ? "" : method.toLowerCase();
        if (m.contains("awq") || m.contains("gptq") || m.contains("quant")) {
            return "compress-llm";
        }
        if (m.contains("eval")) {
            return "eval-hf";
        }
        return "hf-peft-fsdp";
    }

    /** 按 ID 查找配方；不存在返回 null。 */
    private JsonNode findById(List<JsonNode> all, String id) {
        for (JsonNode t : all) {
            if (id.equals(t.path("id").asText())) {
                return t;
            }
        }
        return null;
    }

    /**
     * 能力匹配校验（模态 + 方法）。模态参数为空时跳过对应校验（兼容尚无资产元数据的场景）。
     *
     * @param trainer          配方节点
     * @param method           训练方法
     * @param modelModality    基模模态（可空）
     * @param datasetModalities 数据集模态（可空）
     */
    void assertCapabilitySupported(JsonNode trainer, String method,
                                   String modelModality, List<String> datasetModalities) {
        assertMethodSupported(trainer, method);
        List<String> supportedModel = modalityList(trainer.path("inputs").path("model").path("modalities"));
        if (modelModality != null && !modelModality.isBlank() && !supportedModel.isEmpty()
                && !supportedModel.contains(modelModality.toLowerCase())) {
            throw new BizException(ErrorCode.INVALID_PARAM, "训练配方 " + trainer.path("id").asText()
                    + " 不支持基模模态 " + modelModality + "（支持: " + supportedModel + "）");
        }
        List<String> supportedDs = modalityList(trainer.path("inputs").path("dataset").path("modalities"));
        if (datasetModalities != null && !supportedDs.isEmpty()) {
            for (String m : datasetModalities) {
                if (m != null && !supportedDs.contains(m.toLowerCase())) {
                    throw new BizException(ErrorCode.INVALID_PARAM, "训练配方 " + trainer.path("id").asText()
                            + " 不支持数据集模态 " + m + "（支持: " + supportedDs + "）");
                }
            }
        }
    }

    private List<String> modalityList(JsonNode node) {
        List<String> list = new ArrayList<>();
        node.forEach(n -> list.add(n.asText().toLowerCase()));
        return list;
    }

    /** 能力匹配校验：方法须被配方声明支持（full/pretrain 视同 sft）。 */
    private void assertMethodSupported(JsonNode trainer, String method) {
        if (method == null || method.isBlank()) {
            return;
        }
        List<String> supported = new ArrayList<>();
        trainer.path("methods").forEach(n -> supported.add(n.asText().toLowerCase()));
        if (supported.isEmpty()) {
            return;
        }
        String m = method.toLowerCase();
        String alias = switch (m) {
            case "full", "pretrain" -> "sft";
            default -> m;
        };
        if (!supported.contains(m) && !supported.contains(alias)) {
            throw new BizException(ErrorCode.INVALID_PARAM,
                    "训练配方 " + trainer.path("id").asText() + " 不支持方法 " + m + "（支持: " + supported + "）");
        }
    }

    private static String stripScheme(String endpoint) {
        if (endpoint == null) {
            return "";
        }
        return endpoint.replaceFirst("^https?://", "");
    }
}
