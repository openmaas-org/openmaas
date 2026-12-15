package com.maas.compress.app.service;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.tenant.TenantContext;
import com.maas.compress.domain.entity.CompressionStepLog;
import com.maas.compress.domain.repository.CompressionStepLogRepository;
import jakarta.annotation.PreDestroy;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/** 步骤日志：写入脱敏、快照查询与 SSE 增量推送。 */
@Service
public class CompressionPlanLogService {

    private final CompressionStepLogRepository repository;
    private final CompressionLogRedactor redactor;
    private final ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(2, runnable -> {
        Thread thread = new Thread(runnable, "compress-log-sse");
        thread.setDaemon(true);
        return thread;
    });

    public CompressionPlanLogService(CompressionStepLogRepository repository,
                                     CompressionLogRedactor redactor) {
        this.repository = repository;
        this.redactor = redactor;
    }

    /** 追加一条运行时日志。 */
    public void append(Long tenantId, Long planId, Long runId, Long stepRunId,
                       Long seq, String level, String message) {
        if (stepRunId == null) return;
        String safe = redactor.redact(message);
        if (safe.isBlank()) return;
        repository.save(new CompressionStepLog(null, tenantId, planId, runId, stepRunId,
                seq, normalizeLevel(level), safe, null));
    }

    /** 失败/历史快照。 */
    public List<CompressionStepLog> snapshot(Long planId, Long stepRunId, long afterId, int limit) {
        long tenantId = TenantContext.getTenantId();
        requireStepRun(tenantId, planId, stepRunId);
        return repository.listAfter(tenantId, planId, stepRunId, afterId, limit);
    }

    /** SSE 日志流。 */
    public SseEmitter stream(Long planId, Long stepRunId, long afterId, int limit) {
        long tenantId = TenantContext.getTenantId();
        requireStepRun(tenantId, planId, stepRunId);
        SseEmitter emitter = new SseEmitter(30_000L);
        AtomicLong cursor = new AtomicLong(Math.max(0, afterId));
        AtomicReference<ScheduledFuture<?>> futureRef = new AtomicReference<>();
        Runnable task = () -> {
            try {
                List<CompressionStepLog> rows = repository.listAfter(tenantId, planId, stepRunId,
                        cursor.get(), limit);
                if (rows.isEmpty()) {
                    emitter.send(SseEmitter.event().comment("keepalive"));
                }
                for (CompressionStepLog row : rows) {
                    emitter.send(SseEmitter.event().id(String.valueOf(row.id()))
                            .name("log").data(row));
                    cursor.set(row.id());
                }
            } catch (IOException ex) {
                ScheduledFuture<?> future = futureRef.get();
                if (future != null) future.cancel(false);
                emitter.complete();
            } catch (Exception ex) {
                emitter.completeWithError(ex);
            }
        };
        futureRef.set(scheduler.scheduleWithFixedDelay(task, 0, 1, TimeUnit.SECONDS));
        emitter.onCompletion(() -> cancel(futureRef));
        emitter.onTimeout(() -> cancel(futureRef));
        emitter.onError(ex -> cancel(futureRef));
        return emitter;
    }

    /** 30 天日志清理。 */
    @Scheduled(fixedDelayString = "${maas.compression.plan.log-cleanup-ms:3600000}")
    public void cleanup() {
        repository.deleteOlderThan(30, 2000);
    }

    @PreDestroy
    public void shutdown() {
        scheduler.shutdownNow();
    }

    private void requireStepRun(long tenantId, Long planId, Long stepRunId) {
        if (!repository.existsStepRun(tenantId, planId, stepRunId)) {
            throw new BizException(ErrorCode.NOT_FOUND, "步骤运行不存在");
        }
    }

    private void cancel(AtomicReference<ScheduledFuture<?>> futureRef) {
        ScheduledFuture<?> future = futureRef.get();
        if (future != null) future.cancel(false);
    }

    private String normalizeLevel(String level) {
        if (level == null) return "INFO";
        String value = level.toUpperCase();
        return switch (value) {
            case "DEBUG", "INFO", "WARN", "ERROR" -> value;
            default -> "INFO";
        };
    }
}
