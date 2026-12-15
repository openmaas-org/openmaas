package com.maas.compress.app.service;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.maas.common.core.audit.AuditUser;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.minio.MinioTemplate;
import com.maas.compress.app.dto.StorageGovernanceModels.Candidate;
import com.maas.compress.app.dto.StorageGovernanceModels.CleanupJob;
import com.maas.compress.domain.port.CompressionNotificationPort;
import com.maas.compress.domain.port.CompressionPlanAuditPort;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/** 失败/取消 run 前缀清理：7 天缓冲、取消与到期删除。 */
@Service
public class StorageCleanupService {

    private final JdbcTemplate jdbc;
    private final MinioTemplate minio;
    private final CompressionPlanAuditPort auditPort;
    private final CompressionNotificationPort notificationPort;
    private final String bucket;
    private final String rootPrefix;

    public StorageCleanupService(JdbcTemplate jdbc, MinioTemplate minio,
                                 CompressionPlanAuditPort auditPort,
                                 CompressionNotificationPort notificationPort,
                                 @Value("${maas.storage.artifact-bucket:maas-artifacts}") String bucket,
                                 @Value("${maas.storage.artifact-prefix:compress}") String artifactPrefix) {
        this.jdbc = jdbc;
        this.minio = minio;
        this.auditPort = auditPort;
        this.notificationPort = notificationPort;
        this.bucket = bucket;
        this.rootPrefix = artifactPrefix.endsWith("/") ? artifactPrefix : artifactPrefix + "/";
    }

    /** 只读检查失败 run 前缀是否可清理。 */
    public Candidate checkFailedRun(Long jobId) {
        JobRow job = findJob(jobId);
        if (job == null) return new Candidate("failed_run_prefix", jobId, null, 0,
                java.util.List.of("压缩任务不存在"), java.util.List.of());
        java.util.List<String> blockers = new java.util.ArrayList<>();
        if (!"failed".equals(job.status()) && !"cancelled".equals(job.status())) {
            blockers.add("仅失败/取消任务可清理");
        }
        if (job.outputArtifactId() != null) blockers.add("任务已有产物");
        String prefix = rootPrefix + "tenant-" + job.tenantId() + "/" + slug(job.name(), job.id()) + "/";
        java.util.List<MinioTemplate.ObjectEntry> objects = minio.listObjects(bucket, prefix);
        long bytes = objects.stream().mapToLong(MinioTemplate.ObjectEntry::size).sum();
        if (objects.isEmpty()) blockers.add("前缀下没有可清理对象");
        Long pending = jdbc.queryForObject("""
                SELECT count(*) FROM compress.compression_cleanup_job
                WHERE job_id=? AND status='pending'
                """, Long.class, jobId);
        if (pending != null && pending > 0) blockers.add("该任务已有待清理请求");
        return new Candidate("failed_run_prefix", jobId, prefix, bytes, blockers, java.util.List.of());
    }

    /** 提交失败 run 前缀清理请求。 */
    @Transactional
    public CleanupJob requestFailedRun(Long jobId, String reason) {
        JobRow job = findJob(jobId);
        if (job == null) throw new BizException(ErrorCode.COMPRESS_JOB_NOT_FOUND, "压缩任务不存在");
        if (!"failed".equals(job.status()) && !"cancelled".equals(job.status())) {
            throw new BizException(ErrorCode.COMPRESS_PLAN_STATE, "仅失败/取消任务可清理");
        }
        if (job.outputArtifactId() != null) {
            throw new BizException(ErrorCode.COMPRESS_PLAN_STATE, "任务已有产物，不能清理前缀");
        }
        Long pending = jdbc.queryForObject("""
                SELECT count(*) FROM compress.compression_cleanup_job
                WHERE job_id=? AND status='pending'
                """, Long.class, jobId);
        if (pending != null && pending > 0) {
            throw new BizException(ErrorCode.INVALID_PARAM, "该任务已有待清理请求");
        }
        String prefix = rootPrefix + "tenant-" + job.tenantId() + "/" + slug(job.name(), job.id()) + "/";
        List<MinioTemplate.ObjectEntry> objects = minio.listObjects(bucket, prefix);
        if (objects.isEmpty()) throw new BizException(ErrorCode.NOT_FOUND, "前缀下没有可清理对象");
        long bytes = objects.stream().mapToLong(MinioTemplate.ObjectEntry::size).sum();
        long id = IdWorker.getId();
        OffsetDateTime now = OffsetDateTime.now();
        jdbc.update("""
                INSERT INTO compress.compression_cleanup_job
                  (id,tenant_id,job_id,prefix,status,reason,requested_by,requested_at,purge_after,bytes,object_count)
                VALUES (?,?,?,?,'pending',?,?,?,?,?,?)
                """, id, job.tenantId(), jobId, prefix, safe(reason), actor(), now,
                now.plusDays(7), bytes, objects.size());
        audit("storage.cleanup.request", jobId, Map.of("jobId", jobId, "prefix", prefix));
        return findCleanup(id);
    }

    /** 取消清理请求。 */
    @Transactional
    public CleanupJob cancel(Long cleanupId) {
        CleanupJob job = findCleanup(cleanupId);
        if (!"pending".equals(job.status())) {
            throw new BizException(ErrorCode.COMPRESS_PLAN_STATE, "仅待清理任务可取消");
        }
        jdbc.update("UPDATE compress.compression_cleanup_job SET status='cancelled' WHERE id=?", cleanupId);
        audit("storage.cleanup.cancel", job.jobId(), Map.of("cleanupId", cleanupId));
        return findCleanup(cleanupId);
    }

    /** 查询清理任务。 */
    public List<CleanupJob> jobs(String status, int limit) {
        String sql = "SELECT * FROM compress.compression_cleanup_job"
                + (status == null || status.isBlank() ? "" : " WHERE status=?")
                + " ORDER BY requested_at DESC LIMIT ?";
        int max = Math.max(1, Math.min(limit, 200));
        return status == null || status.isBlank()
                ? jdbc.query(sql, this::mapCleanup, max)
                : jdbc.query(sql, this::mapCleanup, status, max);
    }

    /** 每小时删除到期前缀；如果任务已有产物则恢复为 blocked。 */
    @Scheduled(initialDelayString = "${maas.compression.cleanup.initial-delay-ms:300000}",
            fixedDelayString = "${maas.compression.cleanup.scan-interval-ms:3600000}")
    public void purgeDue() {
        List<CleanupJob> due = jdbc.query("""
                SELECT * FROM compress.compression_cleanup_job
                WHERE status='pending' AND purge_after <= now()
                ORDER BY purge_after ASC LIMIT 50
                """, this::mapCleanup);
        for (CleanupJob cleanup : due) purge(cleanup);
    }

    private void purge(CleanupJob cleanup) {
        JobRow job = findJob(cleanup.jobId());
        if (job != null && job.outputArtifactId() != null) {
            jdbc.update("""
                    UPDATE compress.compression_cleanup_job
                    SET status='blocked', error_message='任务已有产物，取消清理' WHERE id=?
                    """, cleanup.id());
            audit("storage.cleanup.blocked", cleanup.jobId(), Map.of("cleanupId", cleanup.id()));
            notificationPort.cleanupFinished(cleanupTenant(cleanup.id()), cleanup.requestedBy(),
                    cleanup.id(), "blocked", "前缀清理被阻断：任务已有产物");
            return;
        }
        try {
            for (MinioTemplate.ObjectEntry entry : minio.listObjects(bucket, cleanup.prefix())) {
                minio.remove(bucket, entry.objectKey());
            }
            jdbc.update("UPDATE compress.compression_cleanup_job SET status='purged', purged_at=now() WHERE id=?",
                    cleanup.id());
            audit("storage.cleanup.purge", cleanup.jobId(),
                    Map.of("cleanupId", cleanup.id(), "prefix", cleanup.prefix()));
            notificationPort.cleanupFinished(cleanupTenant(cleanup.id()), cleanup.requestedBy(),
                    cleanup.id(), "success", "前缀已清理：" + cleanup.prefix());
        } catch (Exception ex) {
            jdbc.update("UPDATE compress.compression_cleanup_job SET error_message=? WHERE id=?",
                    ex.getMessage(), cleanup.id());
            notificationPort.cleanupFinished(cleanupTenant(cleanup.id()), cleanup.requestedBy(),
                    cleanup.id(), "failed", "前缀清理失败：" + ex.getMessage());
        }
    }

    private JobRow findJob(Long id) {
        List<JobRow> rows = jdbc.query("""
                SELECT id,tenant_id,name,status,output_artifact_id FROM compress.compression_job WHERE id=?
                """, (rs, i) -> new JobRow(rs.getLong("id"), rs.getLong("tenant_id"),
                rs.getString("name"), rs.getString("status"),
                rs.getObject("output_artifact_id", Long.class)), id);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private CleanupJob findCleanup(Long id) {
        List<CleanupJob> rows = jdbc.query("SELECT * FROM compress.compression_cleanup_job WHERE id=?",
                this::mapCleanup, id);
        if (rows.isEmpty()) throw new BizException(ErrorCode.NOT_FOUND, "清理任务不存在");
        return rows.get(0);
    }

    private CleanupJob mapCleanup(java.sql.ResultSet rs, int index) throws java.sql.SQLException {
        return new CleanupJob(rs.getLong("id"), rs.getLong("job_id"), rs.getString("prefix"),
                rs.getString("status"), rs.getString("reason"), rs.getString("requested_by"),
                rs.getObject("requested_at", OffsetDateTime.class),
                rs.getObject("purge_after", OffsetDateTime.class),
                rs.getObject("purged_at", OffsetDateTime.class), rs.getLong("bytes"),
                rs.getInt("object_count"), rs.getString("error_message"));
    }

    private String actor() {
        String value = AuditUser.current();
        return value == null || value.isBlank() ? "system" : value;
    }

    private String safe(String value) {
        return value == null ? "" : value.trim();
    }

    private void audit(String action, Long jobId, Map<String, Object> detail) {
        auditPort.record(action, null, detail);
    }

    private Long cleanupTenant(Long cleanupId) {
        Long tenantId = jdbc.queryForObject(
                "SELECT tenant_id FROM compress.compression_cleanup_job WHERE id=?", Long.class, cleanupId);
        return tenantId == null ? 0L : tenantId;
    }

    private static String slug(String name, Long id) {
        if (name == null || name.isBlank()) return "job-" + id;
        return name.trim().replaceAll("\\s+", "-");
    }

    private record JobRow(Long id, Long tenantId, String name, String status, Long outputArtifactId) {
    }
}
