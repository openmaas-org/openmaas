package com.maas.dataset.app.support;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.dataset.domain.entity.DatasetImportTask;
import com.maas.dataset.domain.repository.DatasetImportTaskRepository;
import com.maas.dataset.domain.statemachine.DatasetImportStateMachine;
import com.maas.dataset.domain.vo.ImportEvent;
import com.maas.dataset.domain.vo.ImportStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;

/** 导入任务转换：CAS 持久化 + 事件追加（单入口，领域差异仅传 sets）。 */
@Service
public class DatasetImportTransitionService {

    private static final Logger log = LoggerFactory.getLogger(DatasetImportTransitionService.class);
    private static final int CAS_ATTEMPTS = 3;

    private final DatasetImportTaskRepository repository;
    private final DatasetImportEventPort eventPort;
    private final DatasetImportEventPublisher eventPublisher;

    public DatasetImportTransitionService(DatasetImportTaskRepository repository,
                                          DatasetImportEventPort eventPort,
                                          DatasetImportEventPublisher eventPublisher) {
        this.repository = repository;
        this.eventPort = eventPort;
        this.eventPublisher = eventPublisher;
    }

    /**
     * 执行一次状态转换（CAS + 事件）。
     *
     * @param taskId    任务 ID
     * @param event     事件
     * @param extraSets 附加更新列（时间戳/错误/输出等，可空）
     * @param operator  操作人（system/user）
     * @param detail    明细（可空）
     * @return 转换后的任务（终态任务原样返回）
     */
    public DatasetImportTask transition(long taskId, ImportEvent event, Map<String, Object> extraSets,
                                        String operator, String detail) {
        for (int attempt = 1; attempt <= CAS_ATTEMPTS; attempt++) {
            DatasetImportTask task = repository.findById(taskId)
                    .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "导入任务不存在: " + taskId));
            if (task.isTerminal()) {
                return task;
            }
            ImportStatus from = task.getStatus();
            ImportStatus to = DatasetImportStateMachine.INSTANCE.transition(from, event);
            Map<String, Object> sets = new LinkedHashMap<>();
            if (extraSets != null) {
                sets.putAll(extraSets);
            }
            sets.put("status", to.wire());
            int rows = repository.casUpdate(taskId, from.wire(), version(task), sets);
            if (rows == 1) {
                eventPort.append(taskId, event.name().toLowerCase(), from.wire(), to.wire(), operator, detail, null);
                DatasetImportTask updated = repository.findById(taskId).orElse(task);
                eventPublisher.publish(updated);
                return updated;
            }
            log.debug("[DATASET TASK CAS] conflict task={} attempt={}", taskId, attempt);
        }
        throw new BizException(ErrorCode.INVALID_PARAM, "导入任务状态冲突，请重试: " + taskId);
    }

    private static int version(DatasetImportTask task) {
        return task.getVersion() == null ? 0 : task.getVersion();
    }
}
