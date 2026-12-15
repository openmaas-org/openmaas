package com.maas.dataset.app.job;

import com.maas.common.task.lifecycle.WatchdogPolicy;
import com.maas.dataset.app.support.DatasetImportTransitionService;
import com.maas.dataset.domain.entity.DatasetImportTask;
import com.maas.dataset.domain.repository.DatasetImportTaskRepository;
import com.maas.dataset.domain.vo.ImportEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.Map;

/** 导入任务看门狗：RUNNING 且「无进展(updated_at)」超时 → FAILED（使用内核 WatchdogPolicy）。
 *  按最后活动时间而非开始时间判定：大/长导入只要持续上报进度即不误杀。 */
@Component
public class DatasetImportWatchdog {

    private static final Logger log = LoggerFactory.getLogger(DatasetImportWatchdog.class);

    private final DatasetImportTaskRepository repository;
    private final DatasetImportTransitionService transitions;
    private final WatchdogPolicy policy;
    private final boolean enabled;

    public DatasetImportWatchdog(DatasetImportTaskRepository repository,
                                 DatasetImportTransitionService transitions,
                                 @Value("${maas.dataset.import.ttl-ms:1800000}") long ttlMs,
                                 @Value("${maas.dataset.import.watchdog-enabled:true}") boolean enabled) {
        this.repository = repository;
        this.transitions = transitions;
        this.policy = new WatchdogPolicy(ttlMs);
        this.enabled = enabled;
    }

    /** 周期巡检（默认 60s）。 */
    @Scheduled(fixedDelayString = "${maas.dataset.import.watchdog-ms:60000}")
    public void scan() {
        if (!enabled || policy.ttlMs() <= 0) {
            return;
        }
        OffsetDateTime now = OffsetDateTime.now();
        OffsetDateTime cutoff = now.minusNanos(policy.ttlMs() * 1_000_000L);
        var stale = repository.listRunningStaleBefore(cutoff, 200);
        for (DatasetImportTask task : stale) {
            transitions.transition(task.getId(), ImportEvent.FAIL,
                    Map.of("error_message", "import inactive timeout", "finished_at", now), "system", "watchdog_timeout");
            log.warn("[DATASET WATCHDOG] no progress task={} updatedAt={}", task.getId(), task.getUpdatedAt());
        }
    }
}
