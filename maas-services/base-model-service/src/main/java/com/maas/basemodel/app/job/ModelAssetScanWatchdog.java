package com.maas.basemodel.app.job;

import com.maas.basemodel.app.support.ModelAssetTransitionService;
import com.maas.basemodel.domain.entity.ModelAssetScanTask;
import com.maas.basemodel.domain.repository.ModelAssetScanTaskRepository;
import com.maas.basemodel.domain.vo.AssetScanEvent;
import com.maas.common.task.lifecycle.WatchdogPolicy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.Map;

/** 基模收尾扫描任务看门狗：RUNNING 超时 → FAILED。 */
@Component
public class ModelAssetScanWatchdog {

    private static final Logger log = LoggerFactory.getLogger(ModelAssetScanWatchdog.class);

    private final ModelAssetScanTaskRepository repository;
    private final ModelAssetTransitionService transitions;
    private final WatchdogPolicy policy;
    private final boolean enabled;

    public ModelAssetScanWatchdog(ModelAssetScanTaskRepository repository,
                                  ModelAssetTransitionService transitions,
                                  @Value("${maas.model.asset.scan.watchdog-ttl-ms:1800000}") long ttlMs,
                                  @Value("${maas.model.asset.scan.watchdog-enabled:true}") boolean enabled) {
        this.repository = repository;
        this.transitions = transitions;
        this.policy = new WatchdogPolicy(ttlMs);
        this.enabled = enabled;
    }

    /** 周期巡检（默认 60s）。 */
    @Scheduled(fixedDelayString = "${maas.model.asset.scan.watchdog-ms:60000}")
    public void scan() {
        if (!enabled || policy.ttlMs() <= 0) {
            return;
        }
        OffsetDateTime cutoff = OffsetDateTime.now().minusNanos(policy.ttlMs() * 1_000_000L);
        for (ModelAssetScanTask task : repository.listRunningStartedBefore(cutoff, 200)) {
            transitions.transition(task.getId(), AssetScanEvent.FAIL,
                    Map.of("error_message", "scan timeout", "finished_at", OffsetDateTime.now()),
                    "system", "watchdog_timeout");
            log.warn("[ASSET SCAN WATCHDOG] timeout task={}", task.getId());
        }
    }
}
