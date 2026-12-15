package com.maas.compress.domain.repository;

import com.maas.compress.domain.entity.CompressionPlanIdempotency;

import java.util.Optional;

/** 方案创建幂等仓储。 */
public interface CompressionPlanIdempotencyRepository {

    /** 事务级 advisory lock，串行化同 key 并发创建。 */
    void lock(Long tenantId, String userId, String idemKey);

    Optional<CompressionPlanIdempotency> find(Long tenantId, String userId, String idemKey);

    CompressionPlanIdempotency save(CompressionPlanIdempotency record);

    int deleteExpired(int limit);
}
