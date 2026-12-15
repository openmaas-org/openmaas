/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.handler;

import com.maas.common.minio.AppOutputPath;
import com.maas.common.runtime.ws.WsPayloads;
import com.maas.serving.app.service.ImageGenTaskService;
import com.maas.serving.app.service.ImageGenTaskSettlementService;
import com.maas.serving.domain.entity.ImageGenTask;
import com.maas.serving.domain.port.ImageGenWorkerCatalog;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 图像生成 TASK_RESULT：成功要求 outputUri；取消确认 cancelled。
 *
 * <p>分层：app/handler。Step 3 尚未接入 MinIO，无 outputUri 的成功结果会被拒绝。</p>
 */
@Component
public class ImageGenTaskResultHandler {

    private static final Logger log = LoggerFactory.getLogger(ImageGenTaskResultHandler.class);

    private final ImageGenTaskService taskService;
    private final ImageGenWorkerCatalog workerCatalog;
    private final ImageGenTaskSettlementService settlementService;

    public ImageGenTaskResultHandler(ImageGenTaskService taskService,
                                     ImageGenWorkerCatalog workerCatalog,
                                     ImageGenTaskSettlementService settlementService) {
        this.taskService = taskService;
        this.workerCatalog = workerCatalog;
        this.settlementService = settlementService;
    }

    /** 处理终态结果。 */
    public void handle(String taskId, String workerId, WsPayloads.TaskResult payload) {
        Long id = parseId(taskId);
        if (id == null) {
            return;
        }
        boolean release = false;
        try {
            if ("cancelled".equals(payload.status())) {
                ImageGenTask task = payload.leaseToken() == null
                        ? taskService.confirmCancel(id, workerId)
                        : taskService.confirmCancel(id, workerId, payload.leaseToken());
                settlementService.settle(task, "imagegen.cancel");
                release = true;
                log.info("[IMAGEGEN RESULT] taskId={} status=cancelled", taskId);
                return;
            }
            if (!"succeeded".equals(payload.status())) {
                ImageGenTask task = payload.leaseToken() == null
                        ? taskService.markFailed(id, workerId, "UNEXPECTED_STATUS",
                                "unexpected result status=" + payload.status())
                        : taskService.markFailed(id, workerId, "UNEXPECTED_STATUS",
                                "unexpected result status=" + payload.status(), payload.leaseToken());
                settlementService.settle(task, "imagegen.fail");
                release = true;
                return;
            }
            ImageGenTask resultTask = taskService.get(id);
            if (resultTask.getCancelRequestedAt() != null) {
                if (payload.leaseToken() == null) {
                    taskService.confirmCancel(id, workerId);
                } else {
                    taskService.confirmCancel(id, workerId, payload.leaseToken());
                }
                settlementService.settle(resultTask, "imagegen.cancel");
                release = true;
                log.info("[IMAGEGEN RESULT] taskId={} completed after cancel; confirmed cancelled", taskId);
                return;
            }
            S3Location output = parseS3(payload.outputUri());
            if (output != null && !isExpectedOutput(resultTask, output)) {
                ImageGenTask invalidTask = payload.leaseToken() == null
                        ? taskService.markFailed(id, workerId, "IMAGEGEN_OUTPUT_INVALID",
                                "worker result output path is outside imagegen app outputs")
                        : taskService.markFailed(id, workerId, "IMAGEGEN_OUTPUT_INVALID",
                                "worker result output path is outside imagegen app outputs",
                                payload.leaseToken());
                settlementService.settle(invalidTask, "imagegen.fail");
                release = true;
                log.warn("[IMAGEGEN RESULT] taskId={} invalid outputUri={}", id, payload.outputUri());
                return;
            }
            if (output == null) {
                ImageGenTask task = payload.leaseToken() == null
                        ? taskService.markFailed(id, workerId, "IMAGEGEN_OUTPUT_MISSING",
                                "worker result missing valid outputUri")
                        : taskService.markFailed(id, workerId, "IMAGEGEN_OUTPUT_MISSING",
                                "worker result missing valid outputUri", payload.leaseToken());
                settlementService.settle(task, "imagegen.fail");
                release = true;
                log.warn("[IMAGEGEN RESULT] taskId={} succeeded without outputUri", taskId);
                return;
            }
            ImageGenTask succeededTask = payload.leaseToken() == null
                    ? taskService.markSucceeded(id, workerId, output.bucket(), output.key())
                    : taskService.markSucceeded(id, workerId, output.bucket(), output.key(),
                            payload.leaseToken());
            settlementService.settle(succeededTask, "imagegen.complete");
            release = true;
            log.info("[IMAGEGEN RESULT] taskId={} status=succeeded output={}",
                    taskId, payload.outputUri());
        } catch (Exception ex) {  // noqa: BLE001 - 租约失效/状态冲突不得拖垮路由
            log.warn("[IMAGEGEN RESULT] failed taskId={} nodeId={}: {}",
                    taskId, workerId, ex.getMessage());
        } finally {
            if (release) {
                workerCatalog.release(workerId);
            }
        }
    }

    /** 校验 worker 输出必须落在当前任务的 imagegen 应用产物路径。 */
    private boolean isExpectedOutput(ImageGenTask task, S3Location output) {
        String expectedKey = AppOutputPath.output(AppOutputPath.App.IMAGEGEN,
                task.getTenantId(), task.getCreatedAt().toInstant(), task.getId(), task.getId(), "png");
        return AppOutputPath.APP_BUCKET.equals(output.bucket())
                && expectedKey.equals(output.key());
    }

    private static S3Location parseS3(String uri) {
        if (uri == null || !uri.startsWith("s3://")) {
            return null;
        }
        String rest = uri.substring("s3://".length());
        int slash = rest.indexOf('/');
        if (slash <= 0 || slash == rest.length() - 1) {
            return null;
        }
        return new S3Location(rest.substring(0, slash), rest.substring(slash + 1));
    }

    private static Long parseId(String taskId) {
        try {
            return taskId == null ? null : Long.valueOf(taskId);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private record S3Location(String bucket, String key) {
    }
}
