package com.maas.compress.domain.repository;

import com.maas.compress.domain.entity.CompressionStepLog;

import java.util.List;

/** 步骤日志仓储。 */
public interface CompressionStepLogRepository {

    CompressionStepLog save(CompressionStepLog log);

    List<CompressionStepLog> listAfter(Long tenantId, Long planId, Long stepRunId,
                                       long afterId, int limit);

    boolean existsStepRun(Long tenantId, Long planId, Long stepRunId);

    int deleteOlderThan(int days, int limit);
}
