/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.app.handler;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.basemodel.app.service.ModelAssetScanStageService;
import com.maas.basemodel.app.support.AssetScanEventPublisher;
import com.maas.basemodel.app.support.ModelAssetEventPort;
import com.maas.basemodel.app.support.ModelAssetTransitionService;
import com.maas.basemodel.domain.entity.ModelAssetScanTask;
import com.maas.basemodel.domain.entity.ModelAssetVariant;
import com.maas.basemodel.domain.port.LicensePolicyPort;
import com.maas.basemodel.domain.repository.ModelAssetScanTaskRepository;
import com.maas.basemodel.domain.repository.ModelAssetVariantRepository;
import com.maas.basemodel.domain.vo.AssetScanEvent;
import com.maas.basemodel.domain.vo.AssetScanStatus;
import com.maas.basemodel.domain.vo.AssetVariantStatus;
import com.maas.basemodel.domain.vo.LicenseDecision;
import com.maas.common.minio.MinioTemplate;
import com.maas.common.runtime.ws.WsPayloads;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 收尾扫描结果处理：非阻断失败仍落库 + 错误汇总。 */
class ModelAssetScanMessageHandlerTest {

    private static final String REPORT = """
            {"variants":[
              {"variant":"default","status":"ready","disposition":"allow",
               "storagePrefix":"s3://b/p/","license":{"matchType":"apache"},
               "architecture":{},"quantization":{},"security":{},"compatibility":{},
               "checks":[{"kind":"onnx","ok":true,"tool":"onnx.checker","detail":"ok","severity":"info"}]},
              {"variant":"onnx","status":"failed","disposition":"block",
               "storagePrefix":"s3://b/p/onnx/","architecture":{},"quantization":{},
               "checks":[{"kind":"onnx","ok":false,"tool":"onnx.checker","severity":"error",
                          "reasonCode":"onnx_structural_error",
                          "detail":"model_O2.onnx: 校验失败 No Op registered for LayerNormalization"}],
               "error":{"code":"onnx_structural_error",
                        "message":"model_O2.onnx: 校验失败 No Op registered for LayerNormalization"}}
            ]}""";

    @Test
    void persistsAllVariantsAndSummarizesFailuresWhenAggregateFailed() throws Exception {
        ModelAssetScanTaskRepository scanTaskRepository = mock(ModelAssetScanTaskRepository.class);
        ModelAssetVariantRepository variantRepository = mock(ModelAssetVariantRepository.class);
        ModelAssetTransitionService transitions = mock(ModelAssetTransitionService.class);
        MinioTemplate minioTemplate = mock(MinioTemplate.class);
        LicensePolicyPort licensePolicy = mock(LicensePolicyPort.class);
        ModelAssetEventPort eventPort = mock(ModelAssetEventPort.class);
        ModelAssetScanStageService stageService = mock(ModelAssetScanStageService.class);
        AssetScanEventPublisher eventPublisher = mock(AssetScanEventPublisher.class);

        ModelAssetScanTask task = new ModelAssetScanTask();
        task.setBaseModelId(7L);
        task.setRevision("main");
        task.setStatus(AssetScanStatus.RUNNING);
        when(scanTaskRepository.findById(99L)).thenReturn(Optional.of(task));
        when(variantRepository.findByKey(anyLong(), anyString(), anyString())).thenReturn(Optional.empty());
        when(licensePolicy.evaluate(any())).thenReturn(LicenseDecision.ALLOW);
        when(minioTemplate.getObject(eq("b"), eq("p/_scan_report.json")))
                .thenReturn(new ByteArrayInputStream(REPORT.getBytes(StandardCharsets.UTF_8)));
        when(transitions.transition(anyLong(), any(), any(), anyString(), any())).thenReturn(task);

        ModelAssetScanMessageHandler handler = new ModelAssetScanMessageHandler(
                scanTaskRepository, variantRepository, transitions, minioTemplate,
                new ObjectMapper(), licensePolicy, eventPort, stageService, eventPublisher,
                new com.maas.basemodel.app.service.BaseModelClassificationService(null));

        // scanner 聚合 status=failed，但报告完整
        handler.onResult("99", new WsPayloads.TaskResult(
                "failed", "s3://b/p/_scan_report.json", null, null, null, null, null));

        ArgumentCaptor<ModelAssetVariant> saved = ArgumentCaptor.forClass(ModelAssetVariant.class);
        verify(variantRepository, org.mockito.Mockito.times(2)).save(saved.capture());
        Map<String, ModelAssetVariant> byVariant = saved.getAllValues().stream()
                .collect(java.util.stream.Collectors.toMap(ModelAssetVariant::getVariant, v -> v));
        assertThat(byVariant.get("default").getStatus()).isEqualTo(AssetVariantStatus.READY);
        ModelAssetVariant onnx = byVariant.get("onnx");
        assertThat(onnx.getStatus()).isEqualTo(AssetVariantStatus.FAILED);
        assertThat(onnx.getErrorMessage()).contains("LayerNormalization");
        assertThat(onnx.getChecksJson()).contains("onnx_structural_error");

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> sets = ArgumentCaptor.forClass(Map.class);
        verify(transitions).transition(eq(99L), eq(AssetScanEvent.COMPLETE), sets.capture(),
                eq("system"), anyString());
        assertThat(String.valueOf(sets.getValue().get("error_message"))).contains("个变体失败");
        assertThat(String.valueOf(sets.getValue().get("summary_json"))).contains("\"failed\":1");
    }

    @Test
    void replayReadsReportAndBackfillsWithoutStatusChange() throws Exception {
        ModelAssetScanTaskRepository scanTaskRepository = mock(ModelAssetScanTaskRepository.class);
        ModelAssetVariantRepository variantRepository = mock(ModelAssetVariantRepository.class);
        MinioTemplate minioTemplate = mock(MinioTemplate.class);
        ModelAssetScanTask task = new ModelAssetScanTask();
        task.setBaseModelId(7L);
        task.setRevision("main");
        task.setStoragePrefix("s3://b/p/");
        task.setStatus(AssetScanStatus.SUCCEEDED);
        task.setVersion(0);
        LicensePolicyPort licensePolicy = mock(LicensePolicyPort.class);
        when(scanTaskRepository.findById(99L)).thenReturn(Optional.of(task));
        when(variantRepository.findByKey(anyLong(), anyString(), anyString())).thenReturn(Optional.empty());
        when(licensePolicy.evaluate(any())).thenReturn(LicenseDecision.ALLOW);
        when(minioTemplate.getObject(eq("b"), eq("p/_scan_report.json")))
                .thenReturn(new ByteArrayInputStream(REPORT.getBytes(StandardCharsets.UTF_8)));

        ModelAssetScanMessageHandler handler = new ModelAssetScanMessageHandler(
                scanTaskRepository, variantRepository, mock(ModelAssetTransitionService.class),
                minioTemplate, new ObjectMapper(), licensePolicy, mock(ModelAssetEventPort.class),
                mock(ModelAssetScanStageService.class), mock(AssetScanEventPublisher.class),
                new com.maas.basemodel.app.service.BaseModelClassificationService(null));

        Map<String, Object> out = handler.replay(99L);
        assertThat(out.get("count")).isEqualTo(2);
        verify(variantRepository, org.mockito.Mockito.times(2)).save(any());
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> sets = ArgumentCaptor.forClass(Map.class);
        verify(scanTaskRepository).casUpdate(eq(99L), eq("succeeded"), eq(0), sets.capture());
        assertThat(String.valueOf(sets.getValue().get("error_message"))).contains("个变体失败");
    }

    @Test
    void marksTaskFailedWhenNoReport() {
        ModelAssetScanTaskRepository scanTaskRepository = mock(ModelAssetScanTaskRepository.class);
        ModelAssetVariantRepository variantRepository = mock(ModelAssetVariantRepository.class);
        ModelAssetTransitionService transitions = mock(ModelAssetTransitionService.class);
        ModelAssetScanTask task = new ModelAssetScanTask();
        task.setBaseModelId(7L);
        task.setRevision("main");
        task.setStatus(AssetScanStatus.RUNNING);
        when(scanTaskRepository.findById(99L)).thenReturn(Optional.of(task));
        when(transitions.transition(anyLong(), any(), any(), anyString(), any())).thenReturn(task);

        ModelAssetScanMessageHandler handler = new ModelAssetScanMessageHandler(
                scanTaskRepository, variantRepository, transitions, mock(MinioTemplate.class),
                new ObjectMapper(), mock(LicensePolicyPort.class), mock(ModelAssetEventPort.class),
                mock(ModelAssetScanStageService.class), mock(AssetScanEventPublisher.class),
                new com.maas.basemodel.app.service.BaseModelClassificationService(null));

        handler.onResult("99", new WsPayloads.TaskResult(
                "failed", null, null, null, null, null, null));

        verify(transitions).transition(eq(99L), eq(AssetScanEvent.FAIL), any(), eq("system"), any());
    }
}
