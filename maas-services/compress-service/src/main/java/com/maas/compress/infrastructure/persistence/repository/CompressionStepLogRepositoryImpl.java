package com.maas.compress.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.maas.compress.domain.entity.CompressionStepLog;
import com.maas.compress.domain.repository.CompressionStepLogRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;

/** JDBC 步骤日志仓储。 */
@Repository
public class CompressionStepLogRepositoryImpl implements CompressionStepLogRepository {

    private final JdbcTemplate jdbc;

    public CompressionStepLogRepositoryImpl(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public CompressionStepLog save(CompressionStepLog log) {
        long id = log.id() == null ? IdWorker.getId() : log.id();
        OffsetDateTime now = OffsetDateTime.now();
        jdbc.update("""
                INSERT INTO compression_step_log
                  (id, tenant_id, plan_id, run_id, step_run_id, seq, level, message, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, id, log.tenantId(), log.planId(), log.runId(), log.stepRunId(),
                log.seq(), log.level(), log.message(), now);
        return new CompressionStepLog(id, log.tenantId(), log.planId(), log.runId(),
                log.stepRunId(), log.seq(), log.level(), log.message(), now);
    }

    @Override
    public List<CompressionStepLog> listAfter(Long tenantId, Long planId, Long stepRunId,
                                              long afterId, int limit) {
        return jdbc.query("""
                SELECT * FROM compression_step_log
                WHERE tenant_id=? AND plan_id=? AND step_run_id=? AND id>?
                ORDER BY id ASC LIMIT ?
                """, mapper(), tenantId, planId, stepRunId, afterId,
                Math.max(1, Math.min(500, limit)));
    }

    @Override
    public boolean existsStepRun(Long tenantId, Long planId, Long stepRunId) {
        Integer count = jdbc.queryForObject("""
                SELECT count(*) FROM compression_step_run sr
                JOIN compression_plan_run r ON r.id = sr.run_id
                WHERE sr.tenant_id=? AND r.plan_id=? AND sr.id=?
                """, Integer.class, tenantId, planId, stepRunId);
        return count != null && count > 0;
    }

    @Override
    public int deleteOlderThan(int days, int limit) {
        return jdbc.update("""
                DELETE FROM compression_step_log WHERE id IN (
                  SELECT id FROM compression_step_log
                  WHERE created_at < now() - (? * interval '1 day')
                  ORDER BY created_at LIMIT ?
                )
                """, Math.max(1, days), Math.max(1, Math.min(5000, limit)));
    }

    private RowMapper<CompressionStepLog> mapper() {
        return (rs, i) -> new CompressionStepLog(rs.getLong("id"), rs.getLong("tenant_id"),
                rs.getLong("plan_id"), rs.getLong("run_id"), rs.getLong("step_run_id"),
                rs.getObject("seq", Long.class), rs.getString("level"), rs.getString("message"),
                rs.getObject("created_at", OffsetDateTime.class));
    }
}
