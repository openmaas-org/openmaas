/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.infrastructure.rpc;

import com.maas.pipeline.domain.entity.PipelineRun;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 流水线站内通知客户端。
 *
 * <p>分层：infrastructure。通知失败只记录日志，不影响运行状态。</p>
 */
@Component
public class PipelineNotificationClient {

    private static final Logger log = LoggerFactory.getLogger(PipelineNotificationClient.class);

    private final RestClient client;

    public PipelineNotificationClient(
            @Value("${maas.services.admin-uri:http://localhost:8090}") String adminUri) {
        this.client = RestClient.builder().baseUrl(adminUri).build();
    }

    /** 终态通知。 */
    public void terminal(PipelineRun run, String status) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("tenantId", run.getTenantId());
        body.put("userId", run.getCreatedBy() == null ? null : String.valueOf(run.getCreatedBy()));
        body.put("type", "pipeline");
        body.put("title", "流水线" + terminalLabel(status));
        body.put("titleKey", "notification.pipeline.title." + terminalKey(status));
        body.put("content", run.getName() + " · " + status);
        body.put("contentKey", "notification.pipeline.content.terminal");
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("name", run.getName());
        params.put("status", status);
        body.put("params", params);
        body.put("link", "/pipeline/runs/" + run.getRunId());
        try {
            client.post().uri("/internal/admin/notifications").body(body).retrieve().toBodilessEntity();
        } catch (Exception ex) {  // noqa: BLE001
            log.warn("[PIPELINE NOTIFY] run={} failed: {}", run.getRunId(), ex.getMessage());
        }
    }

    /** 审批超时通知。 */
    public void approvalTimeout(PipelineRun run) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("tenantId", run.getTenantId());
        body.put("userId", run.getCreatedBy() == null ? null : String.valueOf(run.getCreatedBy()));
        body.put("type", "pipeline");
        body.put("title", "流水线审批超时");
        body.put("titleKey", "notification.pipeline.title.approvalTimeout");
        body.put("content", run.getName() + " 等待审批超过时限");
        body.put("contentKey", "notification.pipeline.content.approvalTimeout");
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("name", run.getName());
        body.put("params", params);
        body.put("link", "/pipeline/runs/" + run.getRunId());
        try {
            client.post().uri("/internal/admin/notifications").body(body).retrieve().toBodilessEntity();
        } catch (Exception ex) {  // noqa: BLE001
            log.warn("[PIPELINE NOTIFY] approval timeout run={} failed: {}", run.getRunId(), ex.getMessage());
        }
    }

    /** 审批结果通知。 */
    public void approval(PipelineRun run, boolean approved, String note) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("tenantId", run.getTenantId());
        body.put("userId", run.getCreatedBy() == null ? null : String.valueOf(run.getCreatedBy()));
        body.put("type", "pipeline");
        body.put("title", approved ? "流水线审批通过" : "流水线审批驳回");
        body.put("titleKey", approved
                ? "notification.pipeline.title.approved" : "notification.pipeline.title.rejected");
        body.put("content", run.getName() + (note == null ? "" : " · " + note));
        body.put("contentKey", "notification.pipeline.content.approval");
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("name", run.getName());
        body.put("params", params);
        body.put("link", "/pipeline/runs/" + run.getRunId());
        try {
            client.post().uri("/internal/admin/notifications").body(body).retrieve().toBodilessEntity();
        } catch (Exception ex) {  // noqa: BLE001
            log.warn("[PIPELINE NOTIFY] approval run={} failed: {}", run.getRunId(), ex.getMessage());
        }
    }

    /** 超预算通知。 */
    public void budgetExceeded(PipelineRun run, double totalCny, double budgetCny) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("tenantId", run.getTenantId());
        body.put("userId", run.getCreatedBy() == null ? null : String.valueOf(run.getCreatedBy()));
        body.put("type", "pipeline");
        body.put("title", "流水线超出预算");
        body.put("titleKey", "notification.pipeline.title.overBudget");
        body.put("content", run.getName() + " 实际 " + totalCny + " CNY，预算 " + budgetCny + " CNY");
        body.put("contentKey", "notification.pipeline.content.overBudget");
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("name", run.getName());
        params.put("total", totalCny);
        params.put("budget", budgetCny);
        body.put("params", params);
        body.put("link", "/pipeline/runs/" + run.getRunId());
        try {
            client.post().uri("/internal/admin/notifications").body(body).retrieve().toBodilessEntity();
        } catch (Exception ex) {  // noqa: BLE001
            log.warn("[PIPELINE NOTIFY] budget run={} failed: {}", run.getRunId(), ex.getMessage());
        }
    }

    private static String terminalLabel(String status) {
        return switch (status) {
            case "SUCCEEDED" -> "运行成功";
            case "FAILED" -> "运行失败";
            case "CANCELLED" -> "已取消";
            default -> "状态更新";
        };
    }

    private static String terminalKey(String status) {
        return switch (status) {
            case "SUCCEEDED" -> "succeeded";
            case "FAILED" -> "failed";
            case "CANCELLED" -> "cancelled";
            default -> "updated";
        };
    }
}
