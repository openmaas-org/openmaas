package com.maas.artifact.app.service;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.maas.artifact.app.dto.ArtifactCleanupCheck;
import com.maas.artifact.app.dto.ArtifactCleanupModels.Job;
import com.maas.artifact.domain.entity.ArtifactAudit;
import com.maas.artifact.domain.repository.ArtifactAuditRepository;
import com.maas.artifact.infrastructure.rpc.ArtifactCleanupNotifier;
import com.maas.common.core.audit.AuditUser;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.minio.MinioTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/** 制品清理：引用检查、7 天缓冲、取消恢复与物理删除。 */
@Service
public class ArtifactCleanupService {

    private final JdbcTemplate jdbc;
    private final MinioTemplate minio;
    private final ArtifactAuditRepository auditRepository;
    private final ArtifactCleanupNotifier notifier;

    public ArtifactCleanupService(JdbcTemplate jdbc, MinioTemplate minio,
                                  ArtifactAuditRepository auditRepository,
                                  ArtifactCleanupNotifier notifier) {
        this.jdbc = jdbc;
        this.minio = minio;
        this.auditRepository = auditRepository;
        this.notifier = notifier;
    }

    /** 设置 legal hold / 保留期。 */
    @Transactional
    public ArtifactCleanupCheck setRetention(Long artifactId, boolean legalHold, String reason,
                                              OffsetDateTime retentionUntil) {
        if (findRow(artifactId) == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "制品不存在");
        }
        jdbc.update("""
                UPDATE artifact.model_artifact
                SET legal_hold=?, legal_hold_reason=?, retention_until=?
                WHERE id=?
                """, legalHold, safe(reason), retentionUntil, artifactId);
        audit(artifactId, "ARTIFACT_RETENTION_POLICY",
                "{\"legalHold\":" + legalHold + "}");
        return check(artifactId);
    }

    /** 只读前置检查，不修改数据。 */
    public ArtifactCleanupCheck check(Long artifactId) {
        ArtifactRow row = findRow(artifactId);
        if (row == null || row.deleted() == 1) {
            return new ArtifactCleanupCheck(false, 0, null, List.of("制品不存在或已删除"));
        }
        List<String> blockers = blockers(row);
        return new ArtifactCleanupCheck(blockers.isEmpty(), row.sizeBytes(),
                row.storageUri(), blockers);
    }

    /** 提交清理请求；通过引用检查后软删除并进入 7 天缓冲。 */
    @Transactional
    public Job request(Long artifactId, String reason) {
        ArtifactRow row = findRow(artifactId);
        if (row == null || row.deleted() == 1) {
            throw new BizException(ErrorCode.NOT_FOUND, "制品不存在");
        }
        List<String> blockers = blockers(row);
        if (!blockers.isEmpty()) {
            throw new BizException(ErrorCode.ARTIFACT_RELEASE_GATE_FAILED,
                    "清理前置检查未通过：" + String.join("；", blockers));
        }
        long jobId = IdWorker.getId();
        OffsetDateTime now = OffsetDateTime.now();
        jdbc.update("""
                INSERT INTO artifact.artifact_cleanup_job
                  (id,tenant_id,artifact_id,status,reason,requested_by,requested_at,purge_after,size_bytes)
                VALUES (?,?,?,'pending',?,?,?,?,?)
                """, jobId, row.tenantId(), artifactId, safe(reason), actor(), now,
                now.plusDays(7), row.sizeBytes());
        jdbc.update("""
                UPDATE artifact.model_artifact
                SET status='deleted', deleted=1, deleted_at=now(), delete_reason=?,
                    cleanup_job_id=?, previous_status=?
                WHERE id=? AND deleted=0
                """, safe(reason), jobId, row.status(), artifactId);
        audit(artifactId, "ARTIFACT_CLEANUP_REQUEST", "{\"jobId\":\"" + jobId + "\"}");
        return findJob(jobId);
    }

    /** 取消清理并恢复制品。 */
    @Transactional
    public Job cancel(Long jobId) {
        Job job = findJob(jobId);
        if (!"pending".equals(job.status())) {
            throw new BizException(ErrorCode.COMPRESS_PLAN_STATE, "仅待清理任务可取消");
        }
        jdbc.update("""
                UPDATE artifact.model_artifact
                SET deleted=0, status=COALESCE(previous_status,'registered'), deleted_at=NULL,
                    delete_reason=NULL, cleanup_job_id=NULL, previous_status=NULL
                WHERE id=? AND cleanup_job_id=?
                """, job.artifactId(), jobId);
        jdbc.update("UPDATE artifact.artifact_cleanup_job SET status='cancelled' WHERE id=?", jobId);
        audit(job.artifactId(), "ARTIFACT_CLEANUP_CANCEL", "{\"jobId\":\"" + jobId + "\"}");
        return findJob(jobId);
    }

    /** 查询清理任务。 */
    public List<Job> jobs(String status, int limit) {
        String sql = "SELECT * FROM artifact.artifact_cleanup_job"
                + (status == null || status.isBlank() ? "" : " WHERE status=?")
                + " ORDER BY requested_at DESC LIMIT ?";
        int max = Math.max(1, Math.min(limit, 200));
        return status == null || status.isBlank()
                ? jdbc.query(sql, this::mapJob, max)
                : jdbc.query(sql, this::mapJob, status, max);
    }

    /** 每小时清理到期任务；引用复查失败则恢复制品并标记 blocked。 */
    @Scheduled(initialDelayString = "${maas.artifact.cleanup.initial-delay-ms:300000}",
            fixedDelayString = "${maas.artifact.cleanup.scan-interval-ms:3600000}")
    public void purgeDue() {
        List<Job> due = jdbc.query("""
                SELECT * FROM artifact.artifact_cleanup_job
                WHERE status='pending' AND purge_after <= now()
                ORDER BY purge_after ASC LIMIT 50
                """, this::mapJob);
        for (Job job : due) {
            purge(job);
        }
    }

    private void purge(Job job) {
        ArtifactRow row = findRow(job.artifactId());
        if (row == null) {
            jdbc.update("UPDATE artifact.artifact_cleanup_job SET status='purged', purged_at=now() WHERE id=?",
                    job.id());
            notifier.notify(job.tenantId(), job.requestedBy(), "success", "制品 " + job.artifactId() + " 已清理");
            return;
        }
        List<String> blockers = blockers(row);
        if (!blockers.isEmpty()) {
            jdbc.update("""
                    UPDATE artifact.model_artifact
                    SET deleted=0, status=COALESCE(previous_status,'registered'), deleted_at=NULL,
                        delete_reason=NULL, cleanup_job_id=NULL, previous_status=NULL
                    WHERE id=?
                    """, job.artifactId());
            jdbc.update("""
                    UPDATE artifact.artifact_cleanup_job
                    SET status='blocked', error_message=? WHERE id=?
                    """, String.join("；", blockers), job.id());
            audit(job.artifactId(), "ARTIFACT_CLEANUP_BLOCKED", "{\"jobId\":\"" + job.id() + "\"}");
            notifier.notify(job.tenantId(), job.requestedBy(), "blocked",
                    "制品 " + job.artifactId() + " 清理被阻断：" + String.join("；", blockers));
            return;
        }
        try {
            removeStorage(row.storageUri());
            jdbc.update("UPDATE training.training_job SET output_artifact_id=NULL WHERE output_artifact_id=?",
                    job.artifactId());
            jdbc.update("DELETE FROM artifact.model_artifact WHERE id=?", job.artifactId());
            jdbc.update("UPDATE artifact.artifact_cleanup_job SET status='purged', purged_at=now() WHERE id=?",
                    job.id());
            audit(job.artifactId(), "ARTIFACT_CLEANUP_PURGE", "{\"jobId\":\"" + job.id() + "\"}");
            notifier.notify(job.tenantId(), job.requestedBy(), "success", "制品 " + job.artifactId() + " 已清理");
        } catch (Exception ex) {
            jdbc.update("UPDATE artifact.artifact_cleanup_job SET error_message=? WHERE id=?",
                    ex.getMessage(), job.id());
            notifier.notify(job.tenantId(), job.requestedBy(), "failed",
                    "制品 " + job.artifactId() + " 清理失败：" + ex.getMessage());
        }
    }

    private List<String> blockers(ArtifactRow row) {
        List<String> blockers = new ArrayList<>();
        if (!"DEV".equals(row.stage())) blockers.add("仅 DEV 制品可清理");
        if (!"compression".equalsIgnoreCase(row.sourceType())
                && !"training".equalsIgnoreCase(row.sourceType())) {
            blockers.add("仅训练/压缩来源制品可清理");
        }
        if (row.legalHold()) {
            blockers.add("制品处于 legal hold");
        }
        if (row.retentionUntil() != null && row.retentionUntil().isAfter(OffsetDateTime.now())) {
            blockers.add("制品仍在保留期内");
        }
        if (row.deleted() == 0 && !"registered".equals(row.status()) && !"available".equals(row.status())) {
            blockers.add("当前状态不可清理");
        }
        countCheck(blockers, "存在子制品",
                "SELECT count(*) FROM artifact.model_artifact WHERE parent_artifact_id=? AND deleted=0",
                row.id());
        countCheck(blockers, "存在公开卡导出/发布记录",
                "SELECT count(*) FROM artifact.artifact_publication WHERE artifact_id=?", row.id());
        countCheck(blockers, "被压缩任务引用",
                "SELECT count(*) FROM compress.compression_job WHERE source_artifact_id=? OR output_artifact_id=?",
                row.id(), row.id());
        countCheck(blockers, "被压缩方案引用",
                "SELECT count(*) FROM compress.compression_plan WHERE inputs_json->>'sourceArtifactId'=?",
                String.valueOf(row.id()));
        countCheck(blockers, "被推理实例引用",
                "SELECT count(*) FROM serving.inference_instance WHERE artifact_id=?", row.id());
        countCheck(blockers, "被图像生成任务引用",
                "SELECT count(*) FROM serving.imagegen_task WHERE adapter_artifact_id=?", row.id());
        countCheck(blockers, "存在评测任务引用",
                "SELECT count(*) FROM eval.eval_task WHERE artifact_id=?", row.id());
        countCheck(blockers, "存在评测结果引用",
                "SELECT count(*) FROM eval.eval_result WHERE artifact_id=?", row.id());
        countCheck(blockers, "存在运行中的训练任务引用",
                "SELECT count(*) FROM training.training_job WHERE output_artifact_id=? AND status IN ('pending','running','paused')",
                row.id());
        return blockers;
    }

    private void countCheck(List<String> blockers, String message, String sql, Object... args) {
        try {
            Long count = jdbc.queryForObject(sql, Long.class, args);
            if (count != null && count > 0) blockers.add(message);
        } catch (Exception ex) {
            blockers.add("引用检查不可用：" + message);
        }
    }

    private ArtifactRow findRow(Long id) {
        List<ArtifactRow> rows = jdbc.query("""
                SELECT id,tenant_id,stage,source_type,status,storage_uri,size_bytes,deleted,
                       legal_hold,retention_until
                FROM artifact.model_artifact WHERE id=?
                """, (rs, i) -> new ArtifactRow(rs.getLong("id"), rs.getLong("tenant_id"),
                rs.getString("stage"), rs.getString("source_type"), rs.getString("status"),
                rs.getString("storage_uri"), rs.getLong("size_bytes"), rs.getInt("deleted"),
                rs.getBoolean("legal_hold"),
                rs.getObject("retention_until", OffsetDateTime.class)), id);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private Job findJob(Long id) {
        List<Job> rows = jdbc.query("SELECT * FROM artifact.artifact_cleanup_job WHERE id=?",
                this::mapJob, id);
        if (rows.isEmpty()) throw new BizException(ErrorCode.NOT_FOUND, "清理任务不存在");
        return rows.get(0);
    }

    private Job mapJob(java.sql.ResultSet rs, int index) throws java.sql.SQLException {
        return new Job(rs.getLong("id"), rs.getLong("tenant_id"), rs.getLong("artifact_id"), rs.getString("status"),
                rs.getString("reason"), rs.getString("requested_by"),
                rs.getObject("requested_at", OffsetDateTime.class),
                rs.getObject("purge_after", OffsetDateTime.class),
                rs.getObject("purged_at", OffsetDateTime.class),
                rs.getObject("size_bytes", Long.class), rs.getString("error_message"));
    }

    private void removeStorage(String uri) {
        if (uri == null || uri.isBlank()) return;
        String[] parsed = MinioTemplate.parseUri(uri);
        String prefix = parsed[1].endsWith("/") ? parsed[1] : parsed[1] + "/";
        for (MinioTemplate.ObjectEntry entry : minio.listObjects(parsed[0], prefix)) {
            minio.remove(parsed[0], entry.objectKey());
        }
    }

    private String actor() {
        String value = AuditUser.current();
        return value == null || value.isBlank() ? "system" : value;
    }

    private String safe(String value) {
        return value == null ? "" : value.trim();
    }

    private void audit(Long artifactId, String action, String detail) {
        try {
            ArtifactAudit audit = new ArtifactAudit();
            audit.setArtifactId(artifactId);
            audit.setAction(action);
            audit.setActor(actor());
            audit.setDetailJson(detail);
            auditRepository.save(audit);
        } catch (RuntimeException ignored) {
            // best-effort
        }
    }

    private record ArtifactRow(Long id, Long tenantId, String stage, String sourceType,
                               String status, String storageUri, long sizeBytes, int deleted,
                               boolean legalHold, OffsetDateTime retentionUntil) {
    }
}
