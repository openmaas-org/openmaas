package com.maas.compress.app.handler;

import com.maas.common.core.tenant.TenantContext;
import com.maas.common.runtime.ws.WsPayloads;
import com.maas.compress.app.service.CompressionPlanLogService;
import com.maas.compress.domain.entity.CompressionJob;
import com.maas.compress.domain.repository.CompressionJobRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** 处理 TASK_LOG：按 plan stepRun 落库。 */
@Component
public class TaskLogHandler {

    private static final Logger log = LoggerFactory.getLogger(TaskLogHandler.class);
    private final CompressionJobRepository jobRepository;
    private final CompressionPlanLogService logService;

    public TaskLogHandler(CompressionJobRepository jobRepository,
                          CompressionPlanLogService logService) {
        this.jobRepository = jobRepository;
        this.logService = logService;
    }

    /** 处理日志事件。 */
    public void handle(String taskId, WsPayloads.TaskLog payload) {
        CompressionJob job = WsTaskSupport.load(jobRepository, taskId);
        if (job == null || job.getPlanStepRunId() == null) {
            log.debug("[LOG] ignored taskId={} reason=no-plan-step", taskId);
            return;
        }
        logService.append(TenantContext.getTenantId(), job.getPlanId(), job.getPlanRunId(),
                job.getPlanStepRunId(), payload.seq(), payload.level(), payload.message());
        log.debug("[LOG] taskId={} stepRun={} level={}", taskId, job.getPlanStepRunId(),
                payload.level());
    }
}
