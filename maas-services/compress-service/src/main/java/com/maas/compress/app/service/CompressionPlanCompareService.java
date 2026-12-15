package com.maas.compress.app.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.tenant.TenantContext;
import com.maas.compress.adapter.web.dto.CompressionPlanCompareRequest;
import com.maas.compress.adapter.web.dto.CompressionPlanCompareResponse;
import com.maas.compress.domain.entity.CompressionPlan;
import com.maas.compress.domain.entity.CompressionPlanRun;
import com.maas.compress.domain.entity.CompressionPlanStep;
import com.maas.compress.domain.entity.CompressionStepRun;
import com.maas.compress.domain.port.CatalogClient;
import com.maas.compress.domain.repository.CompressionPlanRepository;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 方案对比：只允许同源/校准/量化/评测维度的计划直接比较。 */
@Service
public class CompressionPlanCompareService {

    private final CompressionPlanRepository planRepository;
    private final CatalogClient catalogClient;
    private final ObjectMapper objectMapper;

    public CompressionPlanCompareService(CompressionPlanRepository planRepository,
                                         CatalogClient catalogClient,
                                         ObjectMapper objectMapper) {
        this.planRepository = planRepository;
        this.catalogClient = catalogClient;
        this.objectMapper = objectMapper;
    }

    /** 对比 2-5 个 plan。 */
    public CompressionPlanCompareResponse compare(CompressionPlanCompareRequest request) {
        long tenantId = TenantContext.getTenantId();
        List<CompressionPlan> plans = request.planIds().stream()
                .map(id -> planRepository.findById(tenantId, id)
                        .orElseThrow(() -> new BizException(ErrorCode.COMPRESS_PLAN_NOT_FOUND, "压缩方案不存在: " + id)))
                .toList();
        List<Map<String, Object>> dimensions = new ArrayList<>();
        List<CompressionPlanCompareResponse.Item> items = new ArrayList<>();
        List<String> reasons = new ArrayList<>();
        int succeeded = 0;
        for (CompressionPlan plan : plans) {
            List<CompressionPlanStep> steps = planRepository.listSteps(tenantId, plan.id());
            dimensions.add(dimensions(plan, steps));
            CompressionPlanRun run = planRepository.latestRun(tenantId, plan.id()).orElse(null);
            List<CompressionStepRun> stepRuns = run == null ? List.of()
                    : planRepository.listStepRuns(tenantId, run.id());
            boolean reference = !"succeeded".equalsIgnoreCase(plan.status());
            if ("succeeded".equalsIgnoreCase(plan.status())) succeeded++;
            if (!"succeeded".equalsIgnoreCase(plan.status())
                    && !"failed".equalsIgnoreCase(plan.status())) {
                reasons.add("计划 " + plan.id() + " 状态为 " + plan.status() + "，仅 succeeded/failed 可对比");
            }
            Long artifactId = artifactId(stepRuns);
            items.add(new CompressionPlanCompareResponse.Item(plan.id(), plan.name(), plan.status(),
                    reference, durationMs(run), steps.size(), gatePassed(steps, stepRuns),
                    artifactId, artifactSize(artifactId), metrics(steps, stepRuns)));
        }
        if (succeeded == 0) {
            reasons.add("至少需要一个 succeeded 计划");
        }
        String key = comparisonKey(dimensions.get(0));
        boolean same = dimensions.stream().allMatch(d -> key.equals(comparisonKey(d)));
        if (!same) {
            reasons.add("源模型/源制品、校准集、量化方法、评测集或质量报告不一致");
        }
        boolean comparable = reasons.isEmpty() && same;
        ObjectNode dimensionsNode = objectMapper.createObjectNode();
        ArrayNode array = dimensionsNode.putArray("items");
        dimensions.forEach(d -> array.add(objectMapper.valueToTree(d)));
        dimensionsNode.put("comparisonKey", key);
        return new CompressionPlanCompareResponse(comparable, key, dimensionsNode, reasons, items);
    }

    private Map<String, Object> dimensions(CompressionPlan plan, List<CompressionPlanStep> steps) {
        JsonNode inputs = read(plan.inputsJson());
        Map<String, Object> dims = new LinkedHashMap<>();
        dims.put("sourceModelId", inputs.path("sourceModelId").asLong(0));
        dims.put("sourceArtifactId", inputs.path("sourceArtifactId").asLong(0));
        dims.put("calibrationDatasetId", inputs.path("calibrationDatasetId").asLong(0));
        List<String> methods = new ArrayList<>();
        List<String> evalKeys = new ArrayList<>();
        List<String> gateProfiles = new ArrayList<>();
        for (CompressionPlanStep step : steps) {
            JsonNode params = read(step.paramsJson());
            if ("TRANSFORM".equalsIgnoreCase(step.stepType())) {
                methods.add(step.subtype() + ":" + params.path("quantType").asText(""));
            } else if ("EVALUATE".equalsIgnoreCase(step.stepType())) {
                evalKeys.add(params.path("evalTaskId").asText("")
                        + "|" + params.path("evalSetId").asText(""));
            } else if ("GATE".equalsIgnoreCase(step.stepType())) {
                gateProfiles.add(params.path("qualityReportId").asText("")
                        + "|" + params.path("profile").asText(""));
            }
        }
        dims.put("methods", methods);
        dims.put("evalKeys", evalKeys);
        dims.put("gateProfiles", gateProfiles);
        return dims;
    }

    private String comparisonKey(Map<String, Object> dimensions) {
        return sha256(objectMapper.valueToTree(dimensions).toString());
    }

    private Long artifactId(List<CompressionStepRun> stepRuns) {
        for (int i = stepRuns.size() - 1; i >= 0; i--) {
            JsonNode outputs = read(stepRuns.get(i).outputsJson());
            if (outputs.has("artifact_id")) return outputs.path("artifact_id").asLong();
        }
        return null;
    }

    private Long artifactSize(Long artifactId) {
        if (artifactId == null) return null;
        try {
            return catalogClient.requireArtifact(artifactId).sizeBytes();
        } catch (Exception ex) {
            return null;
        }
    }

    private Long durationMs(CompressionPlanRun run) {
        if (run == null || run.startedAt() == null || run.finishedAt() == null) return null;
        return Duration.between(run.startedAt(), run.finishedAt()).toMillis();
    }

    private Boolean gatePassed(List<CompressionPlanStep> steps, List<CompressionStepRun> stepRuns) {
        Map<Long, CompressionPlanStep> byId = new HashMap<>();
        steps.forEach(step -> byId.put(step.id(), step));
        for (CompressionStepRun run : stepRuns) {
            CompressionPlanStep step = byId.get(run.stepId());
            if (step == null || !"GATE".equalsIgnoreCase(step.stepType())) continue;
            JsonNode metrics = read(run.metricsJson());
            if (metrics.has("gatePassed")) return metrics.path("gatePassed").asBoolean();
            return "succeeded".equalsIgnoreCase(run.status());
        }
        return null;
    }

    private JsonNode metrics(List<CompressionPlanStep> steps, List<CompressionStepRun> stepRuns) {
        Map<Long, String> keys = new HashMap<>();
        steps.forEach(step -> keys.put(step.id(), step.stepKey()));
        ObjectNode out = objectMapper.createObjectNode();
        for (CompressionStepRun run : stepRuns) {
            if (run.metricsJson() == null || run.metricsJson().isBlank()) continue;
            out.set(keys.getOrDefault(run.stepId(), String.valueOf(run.stepId())),
                    read(run.metricsJson()));
        }
        return out;
    }

    private JsonNode read(String json) {
        try {
            return json == null || json.isBlank() ? objectMapper.createObjectNode()
                    : objectMapper.readTree(json);
        } catch (Exception ex) {
            return objectMapper.createObjectNode();
        }
    }

    private String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder out = new StringBuilder(digest.length * 2);
            for (byte b : digest) out.append(String.format("%02x", b));
            return out.toString();
        } catch (Exception ex) {
            throw new BizException(ErrorCode.INTERNAL_ERROR, "comparison hash 计算失败");
        }
    }
}
