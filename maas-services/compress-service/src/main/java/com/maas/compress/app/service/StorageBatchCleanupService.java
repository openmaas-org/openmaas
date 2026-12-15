package com.maas.compress.app.service;

import com.maas.compress.app.dto.StorageGovernanceModels.BatchFailure;
import com.maas.compress.app.dto.StorageGovernanceModels.BatchPreview;
import com.maas.compress.app.dto.StorageGovernanceModels.BatchResult;
import com.maas.compress.app.dto.StorageGovernanceModels.Candidate;
import com.maas.compress.app.dto.StorageGovernanceModels.CleanupJob;
import com.maas.compress.app.dto.StorageGovernanceModels.ConditionalCleanup;
import com.maas.compress.app.dto.StorageGovernanceModels.PreviewItem;
import com.maas.compress.app.dto.StorageGovernanceModels.RequestedItem;
import com.maas.compress.app.dto.StorageGovernanceModels.Selection;
import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.audit.AuditUser;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.compress.infrastructure.rpc.HttpArtifactCleanupClient;
import com.maas.common.core.tenant.TenantContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/** 用户批量清理：预览、跨服务提交与补偿。 */
@Service
public class StorageBatchCleanupService {

    private final StorageCleanupService compressionCleanup;
    private final HttpArtifactCleanupClient artifactCleanup;
    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;
    private final StorageGovernanceService governanceService;

    public StorageBatchCleanupService(StorageCleanupService compressionCleanup,
                                      HttpArtifactCleanupClient artifactCleanup,
                                      JdbcTemplate jdbc, ObjectMapper objectMapper,
                                      StorageGovernanceService governanceService) {
        this.compressionCleanup = compressionCleanup;
        this.artifactCleanup = artifactCleanup;
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
        this.governanceService = governanceService;
    }

    /** 批量预览；不修改数据。 */
    public BatchPreview preview(List<Selection> selections) {
        if (selections.size() > 100) {
            throw new BizException(ErrorCode.INVALID_PARAM, "单次最多预览/清理 100 项");
        }
        List<PreviewItem> items = new ArrayList<>();
        long bytes = 0;
        for (Selection selection : selections) {
            PreviewItem item = previewOne(selection);
            items.add(item);
            if (item.eligible()) bytes += item.bytes();
        }
        boolean ready = !items.isEmpty() && items.stream().allMatch(PreviewItem::eligible);
        return new BatchPreview(ready, bytes, items);
    }

    /** 批量提交；全部预览通过后逐个提交，失败时补偿已提交请求。支持 Idempotency-Key。 */
    public BatchResult submit(List<Selection> selections, String reason, String idempotencyKey) {
        if (selections.isEmpty()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "请选择至少一个清理项");
        }
        String userId = actor();
        String hash = requestHash(selections, reason);
        if (idempotencyKey != null && !idempotencyKey.isBlank()) {
            BatchResult cached = cachedResult(userId, idempotencyKey, hash);
            if (cached != null) return cached;
        }
        BatchResult result = execute(selections, reason);
        if (idempotencyKey != null && !idempotencyKey.isBlank()) {
            saveIdempotency(userId, idempotencyKey, hash, result);
        }
        return result;
    }

    /** 条件清理：自动生成候选，跳过阻断项后提交。 */
    public BatchResult conditional(ConditionalCleanup condition) {
        int days = condition.olderThanDays() == null ? 30 : condition.olderThanDays();
        int limit = condition.limit() == null ? 100 : condition.limit();
        String type = condition.type() == null ? "all" : condition.type();
        var dryRun = governanceService.dryRun(days, type, limit);
        List<Selection> selections = dryRun.candidates().stream()
                .filter(c -> c.sourceId() != null)
                .filter(c -> "failed_run_prefix".equals(c.type()) || "dev_artifact".equals(c.type()))
                .map(c -> new Selection(c.type(), c.sourceId()))
                .toList();
        if (selections.isEmpty()) {
            return new BatchResult(false, "没有符合条件的清理候选", List.of(), List.of(), List.of());
        }
        BatchPreview preview = preview(selections);
        List<Selection> eligible = preview.items().stream().filter(PreviewItem::eligible)
                .map(item -> new Selection(item.type(), item.sourceId())).toList();
        List<BatchFailure> blocked = preview.items().stream().filter(item -> !item.eligible())
                .map(item -> new BatchFailure(item.type(), item.sourceId(),
                        String.join("；", item.blockers()))).toList();
        if (eligible.isEmpty()) {
            return new BatchResult(false, "所有候选均被阻断", List.of(), blocked, List.of());
        }
        BatchResult result = execute(eligible, condition.reason());
        List<BatchFailure> failures = new ArrayList<>(result.failures());
        failures.addAll(blocked);
        return new BatchResult(result.success(),
                result.message() + "；跳过阻断 " + blocked.size() + " 项",
                result.requested(), failures, result.compensated());
    }

    private BatchResult execute(List<Selection> selections, String reason) {
        BatchPreview preview = preview(selections);
        if (!preview.ready()) {
            List<BatchFailure> failures = preview.items().stream()
                    .filter(item -> !item.eligible())
                    .map(item -> new BatchFailure(item.type(), item.sourceId(),
                            String.join("；", item.blockers())))
                    .toList();
            return new BatchResult(false, "存在阻断项，未提交任何清理请求", List.of(), failures, List.of());
        }
        List<RequestedItem> requested = new ArrayList<>();
        try {
            for (Selection selection : selections) {
                requested.add(submitOne(selection, reason));
            }
            return new BatchResult(true, "已提交 " + requested.size() + " 个清理请求，进入 7 天缓冲",
                    requested, List.of(), List.of());
        } catch (Exception ex) {
            List<String> compensated = compensate(requested);
            return new BatchResult(false, "批量提交失败：" + ex.getMessage(),
                    List.of(), List.of(new BatchFailure("batch", null, ex.getMessage())), compensated);
        }
    }

    private BatchResult cachedResult(String userId, String key, String hash) {
        List<java.util.Map<String, Object>> rows = jdbc.query("""
                SELECT request_hash,result_json FROM compress.compression_cleanup_idempotency
                WHERE tenant_id=? AND user_id=? AND idem_key=? AND expires_at > now()
                """, (rs, i) -> {
                    java.util.Map<String, Object> row = new java.util.HashMap<>();
                    row.put("hash", rs.getString("request_hash"));
                    row.put("result", rs.getString("result_json"));
                    return row;
                }, TenantContext.getTenantId(), userId, key);
        if (rows.isEmpty()) return null;
        if (!hash.equals(rows.get(0).get("hash"))) {
            throw new BizException(ErrorCode.INVALID_PARAM, "Idempotency-Key 已用于不同的批量清理请求");
        }
        Object result = rows.get(0).get("result");
        if (result == null) {
            throw new BizException(ErrorCode.INVALID_PARAM, "相同幂等请求正在处理中");
        }
        try {
            return objectMapper.readValue(String.valueOf(result), BatchResult.class);
        } catch (Exception ex) {
            throw new IllegalStateException("幂等结果解析失败", ex);
        }
    }

    private void saveIdempotency(String userId, String key, String hash, BatchResult result) {
        try {
            jdbc.update("""
                    INSERT INTO compress.compression_cleanup_idempotency
                      (id,tenant_id,user_id,idem_key,request_hash,result_json,expires_at)
                    VALUES (?,?,?,?,?,?, now() + interval '24 hours')
                    ON CONFLICT (tenant_id,user_id,idem_key) DO UPDATE
                    SET result_json=EXCLUDED.result_json
                    """, IdWorker.getId(), TenantContext.getTenantId(), userId, key, hash,
                    objectMapper.writeValueAsString(result));
        } catch (Exception ignored) {
            // 幂等缓存失败不阻断结果
        }
    }

    private String requestHash(List<Selection> selections, String reason) {
        try {
            String raw = objectMapper.writeValueAsString(java.util.Map.of(
                    "candidates", selections, "reason", reason == null ? "" : reason));
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            return java.util.HexFormat.of().formatHex(md.digest(raw.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (Exception ex) {
            throw new IllegalStateException("计算清理请求哈希失败", ex);
        }
    }

    private String actor() {
        String value = AuditUser.current();
        return value == null || value.isBlank() ? "system" : value;
    }

    private PreviewItem previewOne(Selection selection) {
        if ("failed_run_prefix".equals(selection.type())) {
            Candidate candidate = compressionCleanup.checkFailedRun(selection.sourceId());
            return new PreviewItem("failed_run_prefix", selection.sourceId(), candidate.target(),
                    candidate.bytes(), candidate.blockers().isEmpty(), candidate.blockers());
        }
        if ("dev_artifact".equals(selection.type())) {
            var check = artifactCleanup.check(selection.sourceId());
            return new PreviewItem("dev_artifact", selection.sourceId(), check.target(),
                    check.sizeBytes(), check.eligible(), check.blockers());
        }
        return new PreviewItem(selection.type(), selection.sourceId(), null, 0, false,
                List.of("不支持的清理类型"));
    }

    private RequestedItem submitOne(Selection selection, String reason) {
        if ("failed_run_prefix".equals(selection.type())) {
            CleanupJob job = compressionCleanup.requestFailedRun(selection.sourceId(), reason);
            return new RequestedItem("failed_run_prefix", selection.sourceId(), job.id(),
                    job.jobId(), job.prefix());
        }
        if ("dev_artifact".equals(selection.type())) {
            var check = artifactCleanup.check(selection.sourceId());
            var job = artifactCleanup.request(selection.sourceId(), reason);
            return new RequestedItem("dev_artifact", selection.sourceId(), job.id(),
                    selection.sourceId(), check.target());
        }
        throw new IllegalArgumentException("不支持的清理类型: " + selection.type());
    }

    private List<String> compensate(List<RequestedItem> requested) {
        List<String> compensated = new ArrayList<>();
        for (RequestedItem item : requested) {
            try {
                if ("failed_run_prefix".equals(item.type())) {
                    compressionCleanup.cancel(item.cleanupId());
                } else {
                    artifactCleanup.cancel(item.cleanupId());
                }
                compensated.add(item.type() + ":" + item.sourceId());
            } catch (Exception ignored) {
                // 补偿失败保留为未回滚
            }
        }
        return compensated;
    }
}
