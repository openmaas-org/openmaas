/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.app.service;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.runtime.ws.WsErrorCode;
import com.maas.common.runtime.ws.WsPayloads;
import com.maas.training.adapter.web.dto.JobEventRequest;
import com.maas.training.app.handler.TaskErrorHandler;
import com.maas.training.app.handler.TaskLogHandler;
import com.maas.training.app.handler.TaskProgressHandler;
import com.maas.training.app.handler.TaskResultHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 作业事件摄入（P3）：把 node-agent 上报的 stdout JSON Lines 事件映射为既有 TASK_* 语义。
 *
 * <p>分层：app/service。复用 {@link TaskProgressHandler}/{@link TaskLogHandler}/
 * {@link TaskResultHandler}/{@link TaskErrorHandler}，避免重复实现。</p>
 */
@Service
public class JobEventIngestService {

    private static final Logger log = LoggerFactory.getLogger(JobEventIngestService.class);

    private final TaskProgressHandler progressHandler;
    private final TaskLogHandler logHandler;
    private final TaskResultHandler resultHandler;
    private final TaskErrorHandler errorHandler;

    public JobEventIngestService(TaskProgressHandler progressHandler, TaskLogHandler logHandler,
                                 TaskResultHandler resultHandler, TaskErrorHandler errorHandler) {
        this.progressHandler = progressHandler;
        this.logHandler = logHandler;
        this.resultHandler = resultHandler;
        this.errorHandler = errorHandler;
    }

    /**
     * 摄入单条作业事件。
     *
     * @param jobId 任务 ID（字符串）
     * @param event 作业事件
     * @throws BizException 非法事件类型
     */
    public void ingest(String jobId, JobEventRequest event) {
        String type = event.type();
        if (type == null) {
            throw new BizException(ErrorCode.INVALID_PARAM, "缺少事件类型");
        }
        switch (type) {
            case "progress" -> progressHandler.handle(jobId, new WsPayloads.TaskProgress(
                    event.phase(), event.progress() == null ? 0 : event.progress(),
                    event.step(), event.totalSteps(), event.metrics(), event.etaSeconds()));
            case "log" -> logHandler.handle(jobId, new WsPayloads.TaskLog(
                    event.level(), event.message(), event.seq()));
            case "result" -> resultHandler.handle(jobId, new WsPayloads.TaskResult(
                    event.status(), event.outputUri(), event.checksum(), event.sizeBytes(),
                    event.metrics(), event.durationMs(), event.dryRun()));
            case "error" -> {
                WsErrorCode code = codeOf(event.code());
                errorHandler.handle(jobId, new WsPayloads.TaskError(
                        code, event.message(), null, code.retryable()));
            }
            default -> throw new BizException(ErrorCode.INVALID_PARAM, "未知事件类型: " + type);
        }
        log.debug("[JOB EVENT] jobId={} type={}", jobId, type);
    }

    /**
     * 批量摄入作业事件。
     *
     * @param jobId  任务 ID
     * @param events 事件列表（可空）
     */
    public void ingestAll(String jobId, java.util.List<JobEventRequest> events) {
        if (events == null) {
            return;
        }
        for (JobEventRequest event : events) {
            ingest(jobId, event);
        }
    }

    /** 错误码字符串 → WsErrorCode（非法/未知回退 INTERNAL_ERROR）。 */
    private static WsErrorCode codeOf(String code) {
        if (code == null || code.isBlank()) {
            return WsErrorCode.INTERNAL_ERROR;
        }
        try {
            return WsErrorCode.fromCode(Integer.parseInt(code.trim()));
        } catch (IllegalArgumentException ex) {   // 同时覆盖 NumberFormatException 与未知码
            return WsErrorCode.INTERNAL_ERROR;
        }
    }
}
