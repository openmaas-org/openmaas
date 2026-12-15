package com.maas.basemodel.app.job;

import com.maas.basemodel.app.support.ModelAssetTransitionService;
import com.maas.basemodel.domain.entity.ModelAssetScanTask;
import com.maas.basemodel.domain.repository.ModelAssetScanTaskRepository;
import com.maas.basemodel.domain.vo.AssetScanEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 扫描任务自动重试：FAILED 超退避后重试；耗尽/永久错误 → ABANDONED。 */
@Component
public class ModelAssetScanAutoRetryJob {

    private static final Logger log = LoggerFactory.getLogger(ModelAssetScanAutoRetryJob.class);

    private final ModelAssetScanTaskRepository repository;
    private final ModelAssetTransitionService transitions;
    private final int maxAttempts;
    private final long backoffSeconds;

    public ModelAssetScanAutoRetryJob(ModelAssetScanTaskRepository repository,
                                      ModelAssetTransitionService transitions,
                                      @Value("${maas.model.asset.scan.auto-retry-max-attempts:3}") int maxAttempts,
                                      @Value("${maas.model.asset.scan.auto-retry-backoff-seconds:30}") long backoffSeconds) {
        this.repository = repository;
        this.transitions = transitions;
        this.maxAttempts = maxAttempts;
        this.backoffSeconds = Math.max(1, backoffSeconds);
    }

    /** 周期扫描（默认 30s）。 */
    @Scheduled(fixedDelayString = "${maas.model.asset.scan.auto-retry-ms:30000}")
    public void scan() {
        OffsetDateTime cutoff = OffsetDateTime.now().minusSeconds(backoffSeconds);
        List<ModelAssetScanTask> failed = repository.listFailedFinishedBefore(cutoff, 200);
        for (ModelAssetScanTask task : failed) {
            int attempts = task.getRetryCount() == null ? 0 : task.getRetryCount();
            if (maxAttempts > 0 && attempts >= maxAttempts) {
                transitions.transition(task.getId(), AssetScanEvent.RETRY_EXHAUSTED,
                        Map.of("finished_at", OffsetDateTime.now(),
                                "error_message", "auto retry exhausted after " + attempts + " attempts"),
                        "system", "auto_retry_exhausted");
            } else {
                Map<String, Object> sets = new LinkedHashMap<>();
                sets.put("finished_at", null);
                sets.put("started_at", null);
                sets.put("error_message", null);
                sets.put("retry_count", attempts + 1);
                transitions.transition(task.getId(), AssetScanEvent.RETRY, sets, "system", "auto_retry");
            }
        }
    }
}
