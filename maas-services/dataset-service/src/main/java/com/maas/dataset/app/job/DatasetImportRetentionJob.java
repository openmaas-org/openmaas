package com.maas.dataset.app.job;

import com.maas.common.task.lifecycle.RetentionPolicy;
import com.maas.dataset.domain.entity.DatasetImportTask;
import com.maas.dataset.domain.repository.DatasetImportTaskRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/** 导入任务保留清理（终态按天数/条数；使用内核 RetentionPolicy）。 */
@Component
public class DatasetImportRetentionJob {

    private static final Logger log = LoggerFactory.getLogger(DatasetImportRetentionJob.class);

    private final DatasetImportTaskRepository repository;
    private final RetentionPolicy policy;
    private final boolean enabled;

    public DatasetImportRetentionJob(DatasetImportTaskRepository repository,
                                     @Value("${maas.dataset.import.retention-days:30}") int days,
                                     @Value("${maas.dataset.import.retention-count:20}") int count,
                                     @Value("${maas.dataset.import.cleanup-enabled:true}") boolean enabled) {
        this.repository = repository;
        this.policy = new RetentionPolicy(days, count);
        this.enabled = enabled;
    }

    /** 周期清理（默认每小时）。 */
    @Scheduled(fixedDelayString = "${maas.dataset.import.cleanup-ms:3600000}")
    public void scan() {
        if (!enabled) {
            return;
        }
        int deleted = byAge() + byCount();
        if (deleted > 0) {
            log.info("[DATASET CLEANUP] removed {} terminal task(s)", deleted);
        }
    }

    private int byAge() {
        if (policy.days() <= 0) {
            return 0;
        }
        OffsetDateTime cutoff = OffsetDateTime.now().minusDays(policy.days());
        List<DatasetImportTask> expired = repository.listTerminalBefore(cutoff, 1000);
        return repository.logicDeleteByIds(expired.stream().map(DatasetImportTask::getId).toList());
    }

    private int byCount() {
        if (policy.keepCount() <= 0) {
            return 0;
        }
        List<Long> ids = new ArrayList<>();
        for (Long datasetId : repository.listDistinctDatasetIds()) {
            List<DatasetImportTask> tasks = repository.listTerminalByDataset(datasetId, 0);
            if (tasks.size() > policy.keepCount()) {
                tasks.subList(policy.keepCount(), tasks.size()).forEach(t -> ids.add(t.getId()));
            }
        }
        return repository.logicDeleteByIds(ids);
    }
}
