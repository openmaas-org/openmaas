/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.app;

import com.maas.common.core.exception.BizException;
import com.maas.common.runtime.ws.WsErrorCode;
import com.maas.common.runtime.ws.WsPayloads;
import com.maas.training.adapter.web.dto.JobEventRequest;
import com.maas.training.app.handler.TaskErrorHandler;
import com.maas.training.app.handler.TaskLogHandler;
import com.maas.training.app.handler.TaskProgressHandler;
import com.maas.training.app.handler.TaskResultHandler;
import com.maas.training.app.service.JobEventIngestService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;

/** 作业事件摄入：事件 → 既有 TASK_* 处理器 的委托与错误码映射。 */
class JobEventIngestServiceTest {

    private final TaskProgressHandler progressHandler = Mockito.mock(TaskProgressHandler.class);
    private final TaskLogHandler logHandler = Mockito.mock(TaskLogHandler.class);
    private final TaskResultHandler resultHandler = Mockito.mock(TaskResultHandler.class);
    private final TaskErrorHandler errorHandler = Mockito.mock(TaskErrorHandler.class);
    private final JobEventIngestService service =
            new JobEventIngestService(progressHandler, logHandler, resultHandler, errorHandler);

    @Test
    void progressDelegates() {
        service.ingest("7", new JobEventRequest("progress", "train", 50, 5L, 10L, null, 30L,
                null, null, null, null, null, null, null, null, null, null));
        ArgumentCaptor<WsPayloads.TaskProgress> captor = ArgumentCaptor.forClass(WsPayloads.TaskProgress.class);
        verify(progressHandler).handle(eq("7"), captor.capture());
        assertEquals("train", captor.getValue().phase());
        assertEquals(50, captor.getValue().progress());
        assertEquals(10L, captor.getValue().totalSteps());
    }

    @Test
    void logDelegates() {
        service.ingest("7", new JobEventRequest("log", null, null, null, null, null, null,
                "WARN", "slow", 3L, null, null, null, null, null, null, null));
        ArgumentCaptor<WsPayloads.TaskLog> captor = ArgumentCaptor.forClass(WsPayloads.TaskLog.class);
        verify(logHandler).handle(eq("7"), captor.capture());
        assertEquals("WARN", captor.getValue().level());
        assertEquals("slow", captor.getValue().message());
    }

    @Test
    void resultDelegates() {
        service.ingest("7", new JobEventRequest("result", null, null, null, null, null, null,
                null, null, null, "succeeded", "s3://b/o", "sha256:x", 100L, 1000L, false, null));
        ArgumentCaptor<WsPayloads.TaskResult> captor = ArgumentCaptor.forClass(WsPayloads.TaskResult.class);
        verify(resultHandler).handle(eq("7"), captor.capture());
        assertEquals("succeeded", captor.getValue().status());
        assertEquals("s3://b/o", captor.getValue().outputUri());
    }

    @Test
    void errorMapsCode() {
        service.ingest("7", new JobEventRequest("error", null, null, null, null, null, null,
                null, "oom", null, null, null, null, null, null, null, "4400"));
        ArgumentCaptor<WsPayloads.TaskError> captor = ArgumentCaptor.forClass(WsPayloads.TaskError.class);
        verify(errorHandler).handle(eq("7"), captor.capture());
        assertEquals(WsErrorCode.TRAINING_FAILED, captor.getValue().code());
    }

    @Test
    void unknownTypeRejected() {
        assertThrows(BizException.class, () -> service.ingest("7",
                new JobEventRequest("bogus", null, null, null, null, null, null,
                        null, null, null, null, null, null, null, null, null, null)));
    }
}
