package com.maas.dataset.app.handler;

import com.maas.common.runtime.ws.WsPayloads;
import com.maas.dataset.app.support.DatasetImportTransitionService;
import com.maas.dataset.domain.entity.DatasetImportTask;
import com.maas.dataset.domain.repository.DatasetImportTaskRepository;
import com.maas.dataset.domain.vo.ImportEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.Map;

/** 处理 TASK_ACK：受理转 running，拒绝置 failed（CAS + 事件）。 */
@Component
public class TaskAckHandler {

    private static final Logger log = LoggerFactory.getLogger(TaskAckHandler.class);

    private final DatasetImportTaskRepository repository;
    private final DatasetImportTransitionService transitions;

    public TaskAckHandler(DatasetImportTaskRepository repository, DatasetImportTransitionService transitions) {
        this.repository = repository;
        this.transitions = transitions;
    }

    /** 处理受理确认。 */
    public void handle(String taskId, WsPayloads.TaskAck payload) {
        DatasetImportTask task = WsTaskSupport.load(repository, taskId);
        if (task == null || task.isTerminal()
                || task.getStatus() == com.maas.dataset.domain.vo.ImportStatus.PAUSED) {
            log.warn("ignore TASK_ACK for import task {}", taskId);
            return;
        }
        if (payload.accepted()) {
            transitions.transition(task.getId(), ImportEvent.ACCEPT,
                    Map.of("started_at", OffsetDateTime.now()), "system", null);
        } else {
            transitions.transition(task.getId(), ImportEvent.FAIL,
                    Map.of("error_message", "importer rejected: " + payload.reason(),
                            "finished_at", OffsetDateTime.now()), "system", payload.reason());
        }
    }
}
