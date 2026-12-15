package com.maas.basemodel.app.support;

import com.maas.basemodel.domain.entity.ModelAssetScanTask;
import com.maas.basemodel.domain.repository.ModelAssetScanTaskRepository;
import com.maas.basemodel.domain.statemachine.AssetScanStateMachine;
import com.maas.basemodel.domain.vo.AssetScanEvent;
import com.maas.basemodel.domain.vo.AssetScanStatus;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;

/** 基模收尾扫描任务转换：CAS + 事件（单入口）。 */
@Service
public class ModelAssetTransitionService {

    private static final Logger log = LoggerFactory.getLogger(ModelAssetTransitionService.class);
    private static final int CAS_ATTEMPTS = 3;

    private final ModelAssetScanTaskRepository repository;
    private final ModelAssetEventPort eventPort;
    private final AssetScanEventPublisher eventPublisher;

    public ModelAssetTransitionService(ModelAssetScanTaskRepository repository,
                                       ModelAssetEventPort eventPort,
                                       AssetScanEventPublisher eventPublisher) {
        this.repository = repository;
        this.eventPort = eventPort;
        this.eventPublisher = eventPublisher;
    }

    /** 执行一次状态转换（CAS + 事件）。 */
    public ModelAssetScanTask transition(long taskId, AssetScanEvent event, Map<String, Object> extraSets,
                                         String operator, String detail) {
        return transition(taskId, event, extraSets, operator, detail, null, null);
    }

    /**
     * 执行一次状态转换（CAS + 事件，含触发目标/阶段）。
     *
     * @param target 触发目标（变体名；任务级为 null）
     * @param phase  进度阶段（progress 事件；其它为 null）
     */
    public ModelAssetScanTask transition(long taskId, AssetScanEvent event, Map<String, Object> extraSets,
                                         String operator, String detail, String target, String phase) {
        for (int attempt = 1; attempt <= CAS_ATTEMPTS; attempt++) {
            ModelAssetScanTask task = repository.findById(taskId)
                    .orElseThrow(() -> new BizException(ErrorCode.SCAN_TASK_NOT_FOUND, "扫描任务不存在: " + taskId));
            if (task.isTerminal()) {
                return task;
            }
            AssetScanStatus from = task.getStatus();
            AssetScanStatus to = AssetScanStateMachine.INSTANCE.transition(from, event);
            Map<String, Object> sets = new LinkedHashMap<>();
            if (extraSets != null) {
                sets.putAll(extraSets);
            }
            sets.put("status", to.wire());
            int rows = repository.casUpdate(taskId, from.wire(), version(task), sets);
            if (rows == 1) {
                eventPort.append(taskId, target, event.name().toLowerCase(), from.wire(), to.wire(),
                        operator, detail, phase, com.baomidou.mybatisplus.core.toolkit.IdWorker.getIdStr());
                ModelAssetScanTask updated = repository.findById(taskId).orElse(task);
                eventPublisher.publish(updated);
                return updated;
            }
            log.debug("[ASSET SCAN CAS] conflict task={} attempt={}", taskId, attempt);
        }
        throw new BizException(ErrorCode.INVALID_PARAM, "扫描任务状态冲突，请重试: " + taskId);
    }

    private static int version(ModelAssetScanTask task) {
        return task.getVersion() == null ? 0 : task.getVersion();
    }
}
