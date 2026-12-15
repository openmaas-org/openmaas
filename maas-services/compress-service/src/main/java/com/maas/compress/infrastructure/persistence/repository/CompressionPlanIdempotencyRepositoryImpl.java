package com.maas.compress.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.maas.compress.domain.entity.CompressionPlanIdempotency;
import com.maas.compress.domain.repository.CompressionPlanIdempotencyRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.Optional;

/** JDBC 幂等仓储。 */
@Repository
public class CompressionPlanIdempotencyRepositoryImpl implements CompressionPlanIdempotencyRepository {

    private final JdbcTemplate jdbc;

    public CompressionPlanIdempotencyRepositoryImpl(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void lock(Long tenantId, String userId, String idemKey) {
        jdbc.query("SELECT pg_advisory_xact_lock(hashtext(?))",
                rs -> { }, tenantId + ":" + userId + ":" + idemKey);
    }

    @Override
    public Optional<CompressionPlanIdempotency> find(Long tenantId, String userId, String idemKey) {
        return jdbc.query("""
                SELECT * FROM compression_plan_idempotency
                WHERE tenant_id=? AND user_id=? AND idem_key=? AND expires_at > now()
                """, mapper(), tenantId, userId, idemKey).stream().findFirst();
    }

    @Override
    public CompressionPlanIdempotency save(CompressionPlanIdempotency record) {
        long id = record.id() == null ? IdWorker.getId() : record.id();
        OffsetDateTime now = OffsetDateTime.now();
        jdbc.update("""
                INSERT INTO compression_plan_idempotency
                  (id, tenant_id, user_id, idem_key, request_hash, plan_id, created_at, expires_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (tenant_id, user_id, idem_key) DO NOTHING
                """, id, record.tenantId(), record.userId(), record.idemKey(), record.requestHash(),
                record.planId(), now, record.expiresAt());
        return new CompressionPlanIdempotency(id, record.tenantId(), record.userId(),
                record.idemKey(), record.requestHash(), record.planId(), now, record.expiresAt());
    }

    @Override
    public int deleteExpired(int limit) {
        return jdbc.update("""
                DELETE FROM compression_plan_idempotency WHERE id IN (
                  SELECT id FROM compression_plan_idempotency WHERE expires_at < now()
                  ORDER BY expires_at LIMIT ?
                )
                """, Math.max(1, Math.min(5000, limit)));
    }

    private RowMapper<CompressionPlanIdempotency> mapper() {
        return (rs, i) -> new CompressionPlanIdempotency(rs.getLong("id"),
                rs.getLong("tenant_id"), rs.getString("user_id"), rs.getString("idem_key"),
                rs.getString("request_hash"), rs.getLong("plan_id"),
                rs.getObject("created_at", OffsetDateTime.class),
                rs.getObject("expires_at", OffsetDateTime.class));
    }
}
