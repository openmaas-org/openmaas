package com.maas.compress.adapter.web;

import com.maas.common.core.result.Result;
import com.maas.compress.adapter.web.dto.CompressionStepLogResponse;
import com.maas.compress.adapter.web.dto.CompressionStepLogSnapshot;
import com.maas.compress.app.service.CompressionPlanLogService;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** 压缩步骤日志：快照与 SSE 增量。 */
@RestController
@RequestMapping("/api/v1/compression-plans/{planId}/step-runs/{stepRunId}/logs")
public class CompressionPlanLogController {

    private final CompressionPlanLogService logService;

    public CompressionPlanLogController(CompressionPlanLogService logService) {
        this.logService = logService;
    }

    /** 日志快照或 SSE 流。 */
    @GetMapping
    public Object logs(@PathVariable Long planId,
                       @PathVariable Long stepRunId,
                       @RequestParam(defaultValue = "false") boolean stream,
                       @RequestParam(required = false) Long afterId,
                       @RequestParam(defaultValue = "200") int limit,
                       @RequestHeader(value = "Last-Event-ID", required = false) String lastEventId) {
        long cursor = afterId == null ? parseCursor(lastEventId) : afterId;
        if (stream) {
            return logService.stream(planId, stepRunId, cursor, limit);
        }
        return Result.ok(new CompressionStepLogSnapshot("snapshot",
                logService.snapshot(planId, stepRunId, cursor, limit).stream()
                        .map(row -> new CompressionStepLogResponse(row.id(), row.seq(),
                                row.level(), row.message(), row.createdAt())).toList()));
    }

    private long parseCursor(String value) {
        if (value == null || value.isBlank()) return 0L;
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException ex) {
            return 0L;
        }
    }
}
