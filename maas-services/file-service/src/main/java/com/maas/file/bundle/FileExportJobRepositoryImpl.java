package com.maas.file.bundle;

import java.util.concurrent.ThreadLocalRandom;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

/** JDBC 导出任务仓储。 */
@Repository
public class FileExportJobRepositoryImpl implements FileExportJobRepository {

    private final JdbcTemplate jdbc;

    public FileExportJobRepositoryImpl(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public FileExportJob save(FileExportJob job) {
        long id = job.id() == null
                ? System.currentTimeMillis() * 1000 + ThreadLocalRandom.current().nextInt(1000)
                : job.id();
        OffsetDateTime now = OffsetDateTime.now();
        jdbc.update("""
                INSERT INTO file.file_export_job
                  (id, tenant_id, user_id, domain, source_id, status, message, bucket, object_key,
                   size_bytes, file_count, created_at, started_at, finished_at, expires_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, id, job.tenantId(), job.userId(), job.domain(), job.sourceId(), job.status(),
                job.message(), job.bucket(), job.objectKey(), job.sizeBytes(), job.fileCount(),
                now, job.startedAt(), job.finishedAt(), job.expiresAt());
        return new FileExportJob(id, job.tenantId(), job.userId(), job.domain(), job.sourceId(),
                job.status(), job.message(), job.bucket(), job.objectKey(), job.sizeBytes(),
                job.fileCount(), now, job.startedAt(), job.finishedAt(), job.expiresAt());
    }

    @Override
    public void update(FileExportJob job) {
        jdbc.update("""
                UPDATE file.file_export_job SET status=?, message=?, bucket=?, object_key=?,
                  size_bytes=?, file_count=?, started_at=?, finished_at=?, expires_at=?
                WHERE id=? AND tenant_id=? AND user_id=?
                """, job.status(), job.message(), job.bucket(), job.objectKey(), job.sizeBytes(),
                job.fileCount(), job.startedAt(), job.finishedAt(), job.expiresAt(), job.id(),
                job.tenantId(), job.userId());
    }

    @Override
    public Optional<FileExportJob> find(Long tenantId, String userId, Long id) {
        return jdbc.query("""
                SELECT * FROM file.file_export_job WHERE tenant_id=? AND user_id=? AND id=?
                """, mapper(), tenantId, userId, id).stream().findFirst();
    }

    @Override
    public Optional<FileExportJob> findById(Long id) {
        return jdbc.query("SELECT * FROM file.file_export_job WHERE id=?", mapper(), id)
                .stream().findFirst();
    }

    @Override
    public List<FileExportJob> expired(int limit) {
        return jdbc.query("""
                SELECT * FROM file.file_export_job WHERE expires_at IS NOT NULL AND expires_at < now()
                ORDER BY expires_at LIMIT ?
                """, mapper(), Math.max(1, Math.min(100, limit)));
    }

    @Override
    public void delete(Long id) {
        jdbc.update("DELETE FROM file.file_export_job WHERE id=?", id);
    }

    private RowMapper<FileExportJob> mapper() {
        return (rs, i) -> new FileExportJob(rs.getLong("id"), rs.getLong("tenant_id"),
                rs.getString("user_id"), rs.getString("domain"), rs.getLong("source_id"),
                rs.getString("status"), rs.getString("message"), rs.getString("bucket"),
                rs.getString("object_key"), rs.getObject("size_bytes", Long.class),
                rs.getObject("file_count", Integer.class),
                rs.getObject("created_at", OffsetDateTime.class),
                rs.getObject("started_at", OffsetDateTime.class),
                rs.getObject("finished_at", OffsetDateTime.class),
                rs.getObject("expires_at", OffsetDateTime.class));
    }
}
