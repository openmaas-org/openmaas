package com.maas.compress.app.dto;

import java.util.List;

/** 存储治理只读模型。 */
public final class StorageGovernanceModels {

    private StorageGovernanceModels() {
    }

    /** 分组统计（数量/字节）。 */
    public record Bucket(String key, long count, long bytes) {
    }

    /** 存储概览。 */
    public record Overview(long artifactCount, long artifactBytes,
                           List<Bucket> artifactsByStage, List<Bucket> artifactsBySource,
                           List<Bucket> artifactsByAge,
                           long runCount, List<Bucket> runsByStatus, List<Bucket> runsByAge,
                           long logRows, long logBytes, boolean deletionEnabled) {
    }

    /** 孤儿前缀。 */
    public record OrphanPrefix(String prefix, long objects, long bytes) {
    }

    /** 孤儿前缀扫描结果。 */
    public record OrphanScan(int scannedObjects, int prefixCount, long orphanCount,
                             long orphanBytes, List<OrphanPrefix> orphans,
                             boolean truncated) {
    }

    /** 清理候选。 */
    public record Candidate(String type, Long sourceId, String target, long bytes,
                            List<String> blockers, List<String> warnings) {
    }

    /** 清理 dry-run 结果。 */
    public record DryRun(boolean deletionEnabled, String note, int scanned,
                         int candidateCount, long candidateBytes,
                         List<Candidate> candidates, boolean truncated) {
    }

    /** 清理任务。 */
    public record CleanupJob(Long id, Long jobId, String prefix, String status,
                             String reason, String requestedBy, java.time.OffsetDateTime requestedAt,
                             java.time.OffsetDateTime purgeAfter, java.time.OffsetDateTime purgedAt,
                             long bytes, int objectCount, String errorMessage) {
    }

    /** 批量清理选择项。 */
    public record Selection(String type, Long sourceId) {
    }

    /** 批量预览项。 */
    public record PreviewItem(String type, Long sourceId, String target, long bytes,
                              boolean eligible, List<String> blockers) {
    }

    /** 批量预览结果。 */
    public record BatchPreview(boolean ready, long totalBytes, List<PreviewItem> items) {
    }

    /** 批量执行成功项。 */
    public record RequestedItem(String type, Long sourceId, Long cleanupId, Long jobId, String target) {
    }

    /** 批量执行失败项。 */
    public record BatchFailure(String type, Long sourceId, String message) {
    }

    /** 条件批量清理请求。 */
    public record ConditionalCleanup(String type, Integer olderThanDays, Integer limit, String reason) {
    }

    /** 批量执行结果。 */
    public record BatchResult(boolean success, String message, List<RequestedItem> requested,
                              List<BatchFailure> failures, List<String> compensated) {
    }
}
