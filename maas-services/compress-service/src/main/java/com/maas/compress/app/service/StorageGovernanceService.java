package com.maas.compress.app.service;

import com.maas.common.minio.MinioTemplate;
import com.maas.compress.app.dto.StorageGovernanceModels.Bucket;
import com.maas.compress.app.dto.StorageGovernanceModels.Candidate;
import com.maas.compress.app.dto.StorageGovernanceModels.DryRun;
import com.maas.compress.app.dto.StorageGovernanceModels.OrphanPrefix;
import com.maas.compress.app.dto.StorageGovernanceModels.OrphanScan;
import com.maas.compress.app.dto.StorageGovernanceModels.Overview;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 存储治理只读服务：概览、孤儿前缀扫描、清理候选 dry-run。 */
@Service
public class StorageGovernanceService {

    private static final String NOTE = "dry-run 仅预览；提交清理后进入 7 天缓冲，artifact-service 会再次执行引用检查。";
    private final JdbcTemplate jdbc;
    private final MinioTemplate minio;
    private final String bucket;
    private final String rootPrefix;

    public StorageGovernanceService(JdbcTemplate jdbc, MinioTemplate minio,
                                    @Value("${maas.storage.artifact-bucket:maas-artifacts}") String bucket,
                                    @Value("${maas.storage.artifact-prefix:compress}") String artifactPrefix) {
        this.jdbc = jdbc;
        this.minio = minio;
        this.bucket = bucket;
        this.rootPrefix = artifactPrefix.endsWith("/") ? artifactPrefix : artifactPrefix + "/";
    }

    /** 存储概览：只查数据库，不扫描对象存储。 */
    public Overview overview() {
        long artifactCount = number("SELECT count(*) FROM artifact.model_artifact WHERE deleted=0");
        long artifactBytes = number("SELECT COALESCE(sum(size_bytes),0) FROM artifact.model_artifact WHERE deleted=0");
        List<Bucket> byStage = buckets("""
                SELECT COALESCE(stage,'unknown') k, count(*) c, COALESCE(sum(size_bytes),0) b
                FROM artifact.model_artifact WHERE deleted=0 GROUP BY 1 ORDER BY b DESC
                """);
        List<Bucket> bySource = buckets("""
                SELECT COALESCE(source_type,'unknown') k, count(*) c, COALESCE(sum(size_bytes),0) b
                FROM artifact.model_artifact WHERE deleted=0 GROUP BY 1 ORDER BY b DESC
                """);
        List<Bucket> artifactsByAge = buckets("""
                SELECT CASE WHEN created_at >= now()-interval '7 days' THEN '<7d'
                            WHEN created_at >= now()-interval '30 days' THEN '7-30d'
                            ELSE '>30d' END k,
                       count(*) c, COALESCE(sum(size_bytes),0) b
                FROM artifact.model_artifact WHERE deleted=0 GROUP BY 1 ORDER BY 1
                """);
        long runCount = number("SELECT count(*) FROM compression_plan_run");
        List<Bucket> runsByStatus = buckets("""
                SELECT COALESCE(status,'unknown') k, count(*) c, 0 b
                FROM compression_plan_run GROUP BY 1 ORDER BY c DESC
                """);
        List<Bucket> runsByAge = buckets("""
                SELECT CASE WHEN created_at >= now()-interval '7 days' THEN '<7d'
                            WHEN created_at >= now()-interval '30 days' THEN '7-30d'
                            ELSE '>30d' END k, count(*) c, 0 b
                FROM compression_plan_run GROUP BY 1 ORDER BY 1
                """);
        long logRows = number("SELECT count(*) FROM compression_step_log");
        long logBytes = number("SELECT pg_total_relation_size('compress.compression_step_log')");
        return new Overview(artifactCount, artifactBytes, byStage, bySource, artifactsByAge,
                runCount, runsByStatus, runsByAge, logRows, logBytes, false);
    }

    /** 扫描压缩前缀，返回无对应压缩任务的孤儿前缀。 */
    public OrphanScan scanOrphans(int limit) {
        Map<String, long[]> prefixes = scanPrefixes();
        Set<String> known = knownJobPrefixes();
        List<OrphanPrefix> orphans = prefixes.entrySet().stream()
                .filter(e -> !known.contains(e.getKey()))
                .map(e -> new OrphanPrefix(e.getKey(), e.getValue()[0], e.getValue()[1]))
                .sorted(Comparator.comparingLong(OrphanPrefix::bytes).reversed())
                .toList();
        long bytes = orphans.stream().mapToLong(OrphanPrefix::bytes).sum();
        boolean truncated = orphans.size() > limit;
        return new OrphanScan(prefixes.values().stream().mapToInt(v -> (int) v[0]).sum(),
                prefixes.size(), orphans.size(), bytes,
                truncated ? orphans.subList(0, limit) : orphans, truncated);
    }

    /** 清理候选 dry-run；不执行删除。 */
    public DryRun dryRun(int olderThanDays, String type, int limit) {
        int days = Math.max(1, olderThanDays);
        OffsetDateTime cutoff = OffsetDateTime.now().minusDays(days);
        Map<String, long[]> prefixes = scanPrefixes();
        List<Candidate> candidates = new ArrayList<>();
        if (type == null || type.isBlank() || "all".equals(type) || "failed_run_prefix".equals(type)) {
            candidates.addAll(failedRunCandidates(cutoff, prefixes));
        }
        if (type == null || type.isBlank() || "all".equals(type) || "orphan_prefix".equals(type)) {
            Set<String> known = knownJobPrefixes();
            prefixes.entrySet().stream().filter(e -> !known.contains(e.getKey()))
                    .sorted((a, b) -> Long.compare(b.getValue()[1], a.getValue()[1]))
                    .forEach(e -> candidates.add(new Candidate("orphan_prefix", null, e.getKey(),
                            e.getValue()[1], List.of(), List.of("无对应压缩任务，建议 P1 后清理"))));
        }
        if (type == null || type.isBlank() || "all".equals(type) || "dev_artifact".equals(type)) {
            candidates.addAll(devArtifactCandidates(cutoff));
        }
        candidates.sort(Comparator.comparingLong(Candidate::bytes).reversed());
        long bytes = candidates.stream().mapToLong(Candidate::bytes).sum();
        boolean truncated = candidates.size() > limit;
        return new DryRun(false, NOTE, prefixes.size(), candidates.size(), bytes,
                truncated ? candidates.subList(0, limit) : candidates, truncated);
    }

    private List<Candidate> failedRunCandidates(OffsetDateTime cutoff, Map<String, long[]> prefixes) {
        return jdbc.query("""
                SELECT id,tenant_id,name,created_at FROM compression_job
                WHERE status IN ('failed','cancelled') AND output_artifact_id IS NULL
                  AND created_at < ?
                """, (rs, i) -> {
                    long id = rs.getLong("id");
                    long tenantId = rs.getLong("tenant_id");
                    String name = rs.getString("name");
                    String prefix = rootPrefix + "tenant-" + tenantId + "/" + slug(name, id) + "/";
                    long[] stat = prefixes.get(prefix);
                    if (stat == null || stat[1] <= 0) return null;
                    return new Candidate("failed_run_prefix", id, prefix, stat[1], List.of(),
                            List.of("提交清理后进入 7 天缓冲"));
                }, cutoff).stream().filter(c -> c != null).toList();
    }

    private List<Candidate> devArtifactCandidates(OffsetDateTime cutoff) {
        return jdbc.query("""
                SELECT a.id,a.name,a.storage_uri,a.size_bytes FROM artifact.model_artifact a
                WHERE a.deleted=0 AND a.source_type='compression' AND a.stage='DEV'
                  AND a.created_at < ?
                  AND NOT EXISTS (SELECT 1 FROM artifact.model_artifact c
                                  WHERE c.parent_artifact_id=a.id AND c.deleted=0)
                  AND NOT EXISTS (SELECT 1 FROM compression_job j
                                  WHERE j.source_artifact_id=a.id OR j.output_artifact_id=a.id)
                """, (rs, i) -> new Candidate("dev_artifact", rs.getLong("id"),
                        rs.getString("storage_uri"), rs.getLong("size_bytes"), List.of(),
                        List.of("提交清理时 artifact-service 会再次执行引用检查")), cutoff);
    }

    private Map<String, long[]> scanPrefixes() {
        Map<String, long[]> result = new HashMap<>();
        for (MinioTemplate.ObjectEntry entry : minio.listObjects(bucket, rootPrefix)) {
            String key = entry.objectKey();
            String[] parts = key.split("/");
            if (parts.length < 4) continue;
            String prefix = parts[0] + "/" + parts[1] + "/" + parts[2] + "/";
            long[] stat = result.computeIfAbsent(prefix, k -> new long[2]);
            stat[0]++;
            stat[1] += entry.size();
        }
        return result;
    }

    private Set<String> knownJobPrefixes() {
        Set<String> known = new java.util.HashSet<>();
        jdbc.query("SELECT id,tenant_id,name FROM compression_job", rs -> {
            known.add(rootPrefix + "tenant-" + rs.getLong("tenant_id") + "/"
                    + slug(rs.getString("name"), rs.getLong("id")) + "/");
        });
        jdbc.query("SELECT storage_uri FROM artifact.model_artifact WHERE deleted=0", rs -> {
            String uri = rs.getString("storage_uri");
            if (uri == null) return;
            String marker = "s3://" + bucket + "/";
            if (uri.startsWith(marker)) {
                String key = uri.substring(marker.length());
                if (key.startsWith(rootPrefix)) known.add(key.endsWith("/") ? key : key + "/");
            }
        });
        return known;
    }

    private List<Bucket> buckets(String sql) {
        return new ArrayList<>(jdbc.query(sql, (rs, i) -> new Bucket(
                rs.getString("k"), rs.getLong("c"), rs.getLong("b"))));
    }

    private long number(String sql) {
        Long value = jdbc.queryForObject(sql, Long.class);
        return value == null ? 0 : value;
    }

    private static String slug(String name, Long id) {
        if (name == null || name.isBlank()) return "job-" + id;
        return name.trim().replaceAll("\\s+", "-");
    }
}
