package com.maas.basemodel.app.service;

import com.maas.basemodel.domain.entity.ModelAssetScanTask;
import com.maas.basemodel.domain.repository.ModelAssetScanTaskRepository;
import com.maas.basemodel.domain.vo.AssetScanEvent;
import com.maas.basemodel.domain.vo.AssetScanStatus;
import com.maas.basemodel.app.support.ModelAssetEventPort;
import com.maas.basemodel.app.support.ModelAssetTransitionService;
import com.maas.basemodel.domain.port.RuntimeCommandPort;
import com.maas.basemodel.domain.vo.AssetScanAssignment;
import com.maas.common.core.tenant.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 基模收尾扫描编排（Phase 0 骨架）。
 *
 * <p>拉取成功后异步创建扫描任务；实际变体枚举/校验/解析由 model-scanner 运行时（Phase 1）执行。
 * 受开关 {@code maas.model.asset.scan.enabled} 控制。</p>
 */
@Service
public class ModelAssetScanService {

    private static final Logger log = LoggerFactory.getLogger(ModelAssetScanService.class);

    private final ModelAssetScanTaskRepository repository;
    private final ModelAssetEventPort eventPort;
    private final RuntimeCommandPort commandPort;
    private final ModelAssetTransitionService transitions;
    private final boolean enabled;

    public ModelAssetScanService(ModelAssetScanTaskRepository repository,
                                 ModelAssetEventPort eventPort,
                                 RuntimeCommandPort commandPort,
                                 ModelAssetTransitionService transitions,
                                 @Value("${maas.model.asset.scan.enabled:true}") boolean enabled) {
        this.repository = repository;
        this.eventPort = eventPort;
        this.commandPort = commandPort;
        this.transitions = transitions;
        this.enabled = enabled;
    }

    /**
     * 重启对账：scanner 上报的在途快照中不存在的 RUNNING 扫描任务视为已丢失 → 置 FAILED（可重试/重派）。
     *
     * @param runningTaskIds scanner 当前在途任务 ID（NODE_REGISTER 快照）
     * @param reason         失败原因
     */
    @Transactional
    public void reconcileLost(java.util.List<String> runningTaskIds, String reason) {
        java.util.Set<Long> alive = new java.util.HashSet<>();
        if (runningTaskIds != null) {
            for (String id : runningTaskIds) {
                try {
                    alive.add(Long.valueOf(id));
                } catch (NumberFormatException ignore) {
                    // 非数字 ID 忽略
                }
            }
        }
        for (ModelAssetScanTask task : repository.findByStatus(AssetScanStatus.RUNNING)) {
            if (alive.contains(task.getId())) {
                continue;
            }
            try {
                transitions.transition(task.getId(), AssetScanEvent.FAIL,
                        java.util.Map.of("error_message", reason,
                                "finished_at", java.time.OffsetDateTime.now()),
                        "system", "scanner_reconcile");
                log.warn("[ASSET SCAN RECONCILE] task={} not in scanner snapshot -> failed", task.getId());
            } catch (Exception ex) {  // noqa: BLE001 - 单个失败不影响其余
                log.warn("[ASSET SCAN RECONCILE] task={} transition failed: {}", task.getId(), ex.getMessage());
            }
        }
    }

    /** 拉取成功后触发（受开关控制；幂等：同 model+revision 存在活动任务则跳过）。 */
    @Transactional
    public void onPullSucceeded(Long baseModelId, String revision, String storagePrefix) {
        if (!enabled) {
            log.debug("[ASSET SCAN] disabled, skip baseModelId={}", baseModelId);
            return;
        }
        trigger(baseModelId, revision, storagePrefix);
    }

    /** 触发扫描（人工重扫不受开关限制；幂等：存在活动任务则复用）。 */
    @Transactional
    public ModelAssetScanTask trigger(Long baseModelId, String revision, String storagePrefix) {
        String rev = (revision == null || revision.isBlank()) ? "main" : revision;
        java.util.Optional<ModelAssetScanTask> active = repository.findActive(baseModelId, rev);
        if (active.isPresent()) {
            log.debug("[ASSET SCAN] active task exists, reuse baseModelId={} rev={}", baseModelId, rev);
            return active.get();
        }
        ModelAssetScanTask task = new ModelAssetScanTask();
        task.setBaseModelId(baseModelId);
        task.setRevision(rev);
        task.setStoragePrefix(storagePrefix);
        task.setStatus(AssetScanStatus.PENDING);
        task.setProgress(0);
        task.setRetryCount(0);
        ModelAssetScanTask saved = repository.save(task);
        eventPort.append(saved.getId(), null, AssetScanEvent.SUBMIT.name().toLowerCase(),
                null, AssetScanStatus.PENDING.wire(), "system", "pull succeeded");
        log.info("[ASSET SCAN] created taskId={} baseModelId={} rev={}", saved.getId(), baseModelId, rev);
        dispatchIfScannerOnline(saved, storagePrefix);
        return saved;
    }

    /** 有在线扫描节点则下发；否则保持 pending 等待重派。 */
    private void dispatchIfScannerOnline(ModelAssetScanTask task, String storagePrefix) {
        if (!commandPort.isScannerOnline(TenantContext.getTenantId())) {
            log.debug("[ASSET SCAN] no scanner online, task {} stays pending", task.getId());
            return;
        }
        commandPort.assignAssetScanTask(new AssetScanAssignment(
                task.getId().toString(), task.getBaseModelId(), task.getRevision(), storagePrefix, null));
    }

    /** 扫描节点上线后重派该租户 pending 任务。 */
    @Transactional
    public void redispatchPending(long tenantId) {
        for (ModelAssetScanTask task : repository.findByStatus(AssetScanStatus.PENDING)) {
            dispatchIfScannerOnline(task, task.getStoragePrefix());
        }
    }
}
