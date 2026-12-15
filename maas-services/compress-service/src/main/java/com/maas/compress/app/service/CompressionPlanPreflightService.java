package com.maas.compress.app.service;

import com.maas.common.core.exception.BizException;
import com.maas.compress.adapter.web.dto.CompressionPlanCreateRequest;
import com.maas.compress.adapter.web.dto.CompressionPlanPreflightIssue;
import com.maas.compress.adapter.web.dto.CompressionPlanPreflightResponse;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 保存前方案预检：结构、源、校准集、压缩 worker。 */
@Service
public class CompressionPlanPreflightService {

    private final CompressionPlanCompiler compiler;
    private final CompressJobCommandService commandService;

    public CompressionPlanPreflightService(CompressionPlanCompiler compiler,
                                           CompressJobCommandService commandService) {
        this.compiler = compiler;
        this.commandService = commandService;
    }

    /** 校验未落库的画布定义。 */
    public CompressionPlanPreflightResponse preflight(CompressionPlanCreateRequest request) {
        List<CompressionPlanPreflightIssue> issues = new ArrayList<>();
        try {
            compiler.validateDefinition(request);
        } catch (BizException ex) {
            issues.add(issue("DEFINITION", ex.getMessage(), request));
        }
        if (request.sourceArtifactId() == null && request.sourceModelId() == null) {
            issues.add(new CompressionPlanPreflightIssue("SOURCE_REQUIRED", "必须指定源制品或基模",
                    "error", null, null));
        } else {
            try {
                commandService.assertSourceAvailable(request.sourceModelId(), request.sourceArtifactId());
            } catch (BizException ex) {
                issues.add(new CompressionPlanPreflightIssue("SOURCE_UNAVAILABLE", ex.getMessage(),
                        "error", null, null));
            }
        }
        boolean needsCalibration = request.steps().stream().anyMatch(step ->
                "TRANSFORM".equalsIgnoreCase(step.stepType())
                        && ("awq".equalsIgnoreCase(step.subtype())
                        || "gptq".equalsIgnoreCase(step.subtype())
                        || "prune".equalsIgnoreCase(step.subtype())));
        if (needsCalibration && request.calibrationDatasetId() == null) {
            issues.add(new CompressionPlanPreflightIssue("CALIBRATION_REQUIRED",
                    "方案包含 AWQ/GPTQ/prune 步骤，但未配置校准数据集", "error", null, null));
        } else if (request.calibrationDatasetId() != null) {
            try {
                commandService.assertCalibrationAvailable(request.calibrationDatasetId());
            } catch (BizException ex) {
                issues.add(new CompressionPlanPreflightIssue("CALIBRATION_UNAVAILABLE",
                        ex.getMessage(), "error", null, null));
            }
        }
        Map<String, String> methodStep = new LinkedHashMap<>();
        for (CompressionPlanCreateRequest.Step step : request.steps()) {
            if ("TRANSFORM".equalsIgnoreCase(step.stepType()) && step.subtype() != null) {
                methodStep.putIfAbsent(step.subtype().toLowerCase(), step.stepKey());
            }
        }
        Set<String> methods = new LinkedHashSet<>(methodStep.keySet());
        for (String method : methods) {
            try {
                commandService.assertCompressorsOnline(List.of(method));
            } catch (BizException ex) {
                issues.add(new CompressionPlanPreflightIssue("WORKER_UNAVAILABLE", ex.getMessage(),
                        "warning", methodStep.get(method), null));
            }
        }
        boolean valid = issues.stream().noneMatch(issue -> "error".equals(issue.severity()));
        return new CompressionPlanPreflightResponse(valid, issues);
    }

    private CompressionPlanPreflightIssue issue(String code, String message,
                                                CompressionPlanCreateRequest request) {
        String stepKey = null;
        if (message != null) {
            for (CompressionPlanCreateRequest.Step step : request.steps()) {
                if (message.contains(step.stepKey())) {
                    stepKey = step.stepKey();
                    break;
                }
            }
        }
        return new CompressionPlanPreflightIssue(code, message, "error", stepKey, null);
    }
}
