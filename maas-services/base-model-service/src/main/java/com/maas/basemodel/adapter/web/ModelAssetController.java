package com.maas.basemodel.adapter.web;

import com.maas.basemodel.domain.entity.ModelAssetScanTask;
import com.maas.basemodel.domain.entity.ModelAssetVariant;
import com.maas.basemodel.domain.repository.ModelAssetScanTaskRepository;
import com.maas.basemodel.app.service.ModelAssetComplianceService;
import com.maas.basemodel.app.service.ModelAssetScanDetailService;
import com.maas.basemodel.app.service.ModelAssetScanService;
import com.maas.basemodel.app.support.ModelAssetTransitionService;
import com.maas.basemodel.domain.vo.AssetScanEvent;
import com.maas.basemodel.domain.entity.BaseModel;
import com.maas.basemodel.domain.repository.BaseModelRepository;
import com.maas.basemodel.adapter.web.dto.AssetVariantAckRequest;
import com.maas.basemodel.domain.repository.ModelAssetVariantRepository;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.result.Result;
import com.maas.common.web.security.RequirePermission;
import com.maas.common.web.security.UserContext;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.http.ResponseEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import java.time.OffsetDateTime;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 基模收尾（变体资产/扫描任务）只读接口（Phase 0 骨架）。 */
@Tag(name = "基模收尾", description = "变体资产与扫描任务（只读）")
@RestController
@RequestMapping("/api/v1")
@RequirePermission(module = "baseModel", action = "read")
public class ModelAssetController {

    private final ModelAssetVariantRepository variantRepository;
    private final ModelAssetScanTaskRepository scanTaskRepository;
    private final ModelAssetComplianceService complianceService;
    private final ModelAssetScanDetailService scanDetailService;
    private final ModelAssetScanService scanService;
    private final ModelAssetTransitionService scanTransitions;
    private final BaseModelRepository baseModelRepository;
    private final JdbcTemplate jdbcTemplate;
    private final com.maas.basemodel.app.handler.ModelAssetScanMessageHandler scanMessageHandler;

    public ModelAssetController(ModelAssetVariantRepository variantRepository,
                                ModelAssetScanTaskRepository scanTaskRepository,
                                ModelAssetComplianceService complianceService,
                                ModelAssetScanDetailService scanDetailService,
                                ModelAssetScanService scanService,
                                ModelAssetTransitionService scanTransitions,
                                BaseModelRepository baseModelRepository,
                                JdbcTemplate jdbcTemplate,
                                com.maas.basemodel.app.handler.ModelAssetScanMessageHandler scanMessageHandler) {
        this.scanMessageHandler = scanMessageHandler;
        this.variantRepository = variantRepository;
        this.scanTaskRepository = scanTaskRepository;
        this.complianceService = complianceService;
        this.scanDetailService = scanDetailService;
        this.scanService = scanService;
        this.scanTransitions = scanTransitions;
        this.baseModelRepository = baseModelRepository;
        this.jdbcTemplate = jdbcTemplate;
    }

    /** 收尾扫描面板汇总（任务 + 事件 + 各变体 stages/安全/文件数，一次取回）。 */
    @Operation(summary = "收尾扫描面板汇总", description = "任务+事件+各变体阶段/安全/文件数，替代按变体 N+1")
    @GetMapping("/base-models/{id}/asset-scan-summary")
    public Result<Map<String, Object>> assetScanSummary(
            @Parameter(description = "基模 ID") @PathVariable Long id,
            @Parameter(description = "版本") @RequestParam(required = false) String revision) {
        return Result.ok(scanDetailService.batchSummary(id, revision));
    }

    /** 某基模的变体资产列表。 */
    @Operation(summary = "变体资产列表", description = "按基模（可选版本）返回变体资产")
    @GetMapping("/base-models/{id}/variants")
    public Result<List<Map<String, Object>>> variants(
            @Parameter(description = "基模 ID") @PathVariable Long id,
            @Parameter(description = "版本") @RequestParam(required = false) String revision,
            @Parameter(description = "仅返回可调度变体")
            @RequestParam(name = "schedulableOnly", required = false, defaultValue = "false")
            boolean schedulableOnly) {
        List<ModelAssetVariant> variants = schedulableOnly
                ? variantRepository.listSchedulableByModel(id, revision)
                : variantRepository.listByModel(id, revision, 0);
        List<Map<String, Object>> out = new ArrayList<>();
        for (ModelAssetVariant v : variants) {
            out.add(toVariant(v));
        }
        return Result.ok(out);
    }

    /** 变体资产详情。 */
    @Operation(summary = "变体资产详情")
    @GetMapping("/model-asset-variants/{id}")
    public Result<Map<String, Object>> variant(@PathVariable Long id) {
        ModelAssetVariant v = variantRepository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "变体不存在: " + id));
        return Result.ok(toVariant(v));
    }

    /** 变体合规人工确认（warn 放行 / 拒绝）。 */
    @Operation(summary = "变体合规确认", description = "warn 变体放行（ready）或拒绝（blocked）")
    @RequirePermission(module = "baseModel", action = "update")
    @PostMapping("/model-asset-variants/{id}/ack")
    public Result<Map<String, Object>> ack(@PathVariable Long id,
                                           @RequestBody(required = false) AssetVariantAckRequest req) {
        boolean approved = req == null || req.approved() == null || req.approved();
        String note = req == null ? null : req.note();
        UserContext user = UserContext.get();
        Long operatorId = parseUserId(user == null ? null : user.getUserId());
        String operatorName = user == null ? "system" : user.getUsername();
        return Result.ok(toVariant(complianceService.ack(id, approved, note, operatorId, operatorName)));
    }

    /** 变体人工重扫（blocked/quarantined → scanning）。 */
    @Operation(summary = "变体人工重扫")
    @RequirePermission(module = "baseModel", action = "update")
    @PostMapping("/model-asset-variants/{id}/rescan")
    public Result<Map<String, Object>> rescan(@PathVariable Long id) {
        return Result.ok(toVariant(complianceService.rescan(id, operatorName())));
    }

    /** 变体永久禁用（→ abandoned）。 */
    @Operation(summary = "变体永久禁用")
    @RequirePermission(module = "baseModel", action = "update")
    @PostMapping("/model-asset-variants/{id}/abandon")
    public Result<Map<String, Object>> abandon(@PathVariable Long id) {
        return Result.ok(toVariant(complianceService.abandon(id, operatorName())));
    }

    /** 批量操作请求（变体 ID 列表）。 */
    public record VariantIdsRequest(List<Long> ids) {
    }

    /** 批量放行/拒绝请求。 */
    public record BatchAckRequest(List<Long> ids, Boolean approved, String note) {
    }

    /** 批量放行/拒绝（逐条；返回成功数与失败明细）。 */
    @Operation(summary = "变体批量放行/拒绝")
    @RequirePermission(module = "baseModel", action = "update")
    @PostMapping("/model-asset-variants/batch/ack")
    public Result<Map<String, Object>> batchAck(@RequestBody BatchAckRequest req) {
        boolean approved = req == null || req.approved() == null || req.approved();
        String note = req == null ? null : req.note();
        UserContext user = UserContext.get();
        Long operatorId = parseUserId(user == null ? null : user.getUserId());
        String operatorName = user == null ? "system" : user.getUsername();
        return Result.ok(batch(req == null ? null : req.ids(),
                id -> complianceService.ack(id, approved, note, operatorId, operatorName)));
    }

    /** 批量重扫。 */
    @Operation(summary = "变体批量重扫")
    @RequirePermission(module = "baseModel", action = "update")
    @PostMapping("/model-asset-variants/batch/rescan")
    public Result<Map<String, Object>> batchRescan(@RequestBody VariantIdsRequest req) {
        return Result.ok(batch(req == null ? null : req.ids(),
                id -> complianceService.rescan(id, operatorName())));
    }

    /** 批量永久禁用。 */
    @Operation(summary = "变体批量永久禁用")
    @RequirePermission(module = "baseModel", action = "update")
    @PostMapping("/model-asset-variants/batch/abandon")
    public Result<Map<String, Object>> batchAbandon(@RequestBody VariantIdsRequest req) {
        return Result.ok(batch(req == null ? null : req.ids(),
                id -> complianceService.abandon(id, operatorName())));
    }

    /** 逐条执行批量操作，收集失败明细。 */
    private Map<String, Object> batch(List<Long> ids, java.util.function.Consumer<Long> op) {
        int ok = 0;
        List<String> failed = new ArrayList<>();
        for (Long id : ids == null ? List.<Long>of() : ids) {
            try {
                op.accept(id);
                ok += 1;
            } catch (Exception ex) {  // noqa: BLE001
                failed.add(id + ": " + ex.getMessage());
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", ok);
        out.put("failed", failed);
        return out;
    }

    /** 手动触发/重新分析：按基模整体触发收尾扫描。 */
    @Operation(summary = "触发基模收尾分析", description = "无活动任务则创建并下发扫描任务；已存在活动任务则复用")
    @RequirePermission(module = "baseModel", action = "update")
    @PostMapping("/base-models/{id}/asset-scan")
    public Result<Map<String, Object>> triggerAssetScan(@PathVariable Long id) {
        BaseModel model = baseModelRepository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.BASE_MODEL_NOT_FOUND, "基模不存在: " + id));
        String prefix = model.getModelUri();
        if (prefix == null || prefix.isBlank()) {
            throw new BizException(ErrorCode.BASE_MODEL_NOT_PULLED, "尚未拉取，无法分析");
        }
        var task = scanService.trigger(id, model.getSourceRevision(), prefix);
        return Result.ok(toTask(task));
    }

    /** 取消收尾扫描任务。 */
    @Operation(summary = "取消收尾扫描任务")
    @RequirePermission(module = "baseModel", action = "update")
    @PostMapping("/model-asset-scan-tasks/{id}/cancel")
    public Result<Map<String, Object>> cancelScan(@PathVariable Long id) {
        ModelAssetScanTask task = scanTaskRepository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.SCAN_TASK_NOT_FOUND, "扫描任务不存在: " + id));
        if (!task.isTerminal()) {
            java.util.Map<String, Object> sets = new java.util.HashMap<>();
            sets.put("finished_at", OffsetDateTime.now());
            sets.put("error_message", null);
            scanTransitions.transition(task.getId(), AssetScanEvent.CANCEL, sets, operatorName(), "cancelled by user");
        }
        return Result.ok(toTask(scanTaskRepository.findById(id).orElse(task)));
    }

    /** 重放回填：从任务存储前缀的 `_scan_report.json` 重新回填变体（修复后回填历史任务）。 */
    @Operation(summary = "重放回填扫描报告", description = "按任务重新读取报告并回填变体与汇总，不改变任务状态")
    @PostMapping("/model-asset-scan-tasks/{id}/replay")
    public Result<Map<String, Object>> replayScan(@PathVariable Long id) {
        return Result.ok(scanMessageHandler.replay(id));
    }

    /** 变体收尾扫描详情（阶段/校验/安全/文件/许可/兼容/溯源）。 */
    @Operation(summary = "变体扫描详情")
    @GetMapping("/model-asset-variants/{id}/scan-detail")
    public Result<Map<String, Object>> scanDetail(@PathVariable Long id) {
        return Result.ok(scanDetailService.detail(id));
    }

    /** 收尾扫描任务事件。 */
    @Operation(summary = "收尾扫描任务事件")
    @GetMapping("/model-asset-scan-tasks/{id}/events")
    public Result<List<Map<String, Object>>> scanTaskEvents(@PathVariable Long id) {
        return Result.ok(scanDetailService.taskEvents(id));
    }

    /** 变体报告打包导出（ZIP：报告/SBOM/溯源/摘要）。 */
    @Operation(summary = "变体报告打包导出")
    @GetMapping("/model-asset-variants/{id}/export")
    public ResponseEntity<byte[]> exportBundle(@PathVariable Long id) {
        byte[] data = scanDetailService.exportBundle(id);
        String filename = "model-asset-" + id + ".zip";
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .body(data);
    }

    /** 变体事件（确认/重扫等）。 */
    @Operation(summary = "变体事件")
    @GetMapping("/model-asset-variants/{id}/events")
    public Result<List<Map<String, Object>>> variantEvents(@PathVariable Long id) {
        return Result.ok(scanDetailService.variantEvents(id));
    }

    /** 资产健康指标（变体分布 / 扫描任务耗时）。 */
    @Operation(summary = "资产健康指标", description = "近 N 天变体状态分布与扫描任务 P50/P95 耗时")
    @GetMapping("/model-assets/metrics")
    public Result<Map<String, Object>> metrics(
            @Parameter(description = "统计天数") @RequestParam(defaultValue = "7") int days) {
        long tenantId = com.maas.common.core.tenant.TenantContext.getTenantId();
        int range = Math.max(1, Math.min(days, 90));
        OffsetDateTime since = OffsetDateTime.now().minusDays(range);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("rangeDays", range);
        out.put("generatedAt", OffsetDateTime.now());

        List<Map<String, Object>> byStatus = jdbcTemplate.queryForList(
                "SELECT status, count(*) AS cnt FROM model_asset_variant "
                        + "WHERE deleted = 0 AND tenant_id = ? AND created_at >= ? GROUP BY status",
                tenantId, since);
        Map<String, Long> variantStatus = new LinkedHashMap<>();
        long total = 0;
        for (Map<String, Object> row : byStatus) {
            long cnt = ((Number) row.get("cnt")).longValue();
            variantStatus.put(String.valueOf(row.get("status")), cnt);
            total += cnt;
        }
        Map<String, Object> models = new LinkedHashMap<>();
        models.put("total", jdbcTemplate.queryForObject(
                "SELECT count(*) FROM base_model WHERE deleted = 0 AND tenant_id = ?",
                Long.class, tenantId));
        out.put("models", models);

        Map<String, Object> variants = new LinkedHashMap<>();
        variants.put("total", total);
        variants.put("byStatus", variantStatus);
        variants.put("failureReasons", jdbcTemplate.queryForList(
                "SELECT COALESCE(NULLIF(reason_json, '')::jsonb->>'code', "
                        + "NULLIF(error_json, '')::jsonb->>'code', 'unknown') AS reason, "
                        + "count(*) AS cnt FROM model_asset_variant "
                        + "WHERE deleted = 0 AND tenant_id = ? AND created_at >= ? AND status <> 'ready' "
                        + "GROUP BY reason ORDER BY cnt DESC",
                tenantId, since));
        out.put("variants", variants);

        List<Map<String, Object>> byTask = jdbcTemplate.queryForList(
                "SELECT status, count(*) AS cnt FROM model_asset_scan_task "
                        + "WHERE deleted = 0 AND tenant_id = ? AND created_at >= ? GROUP BY status",
                tenantId, since);
        Map<String, Long> taskStatus = new LinkedHashMap<>();
        long taskTotal = 0;
        for (Map<String, Object> row : byTask) {
            long cnt = ((Number) row.get("cnt")).longValue();
            taskStatus.put(String.valueOf(row.get("status")), cnt);
            taskTotal += cnt;
        }
        Map<String, Object> tasks = new LinkedHashMap<>();
        tasks.put("total", taskTotal);
        tasks.put("byStatus", taskStatus);
        tasks.put("p50Seconds", percentileSeconds(tenantId, since, 0.5));
        tasks.put("p95Seconds", percentileSeconds(tenantId, since, 0.95));
        out.put("scanTasks", tasks);
        return Result.ok(out);
    }

    private Double percentileSeconds(long tenantId, OffsetDateTime since, double p) {
        try {
            Double v = jdbcTemplate.queryForObject(
                    "SELECT percentile_cont(?) WITHIN GROUP (ORDER BY "
                            + "EXTRACT(EPOCH FROM (finished_at - started_at))) "
                            + "FROM model_asset_scan_task WHERE deleted = 0 AND tenant_id = ? "
                            + "AND status IN ('succeeded','failed') AND started_at IS NOT NULL "
                            + "AND finished_at IS NOT NULL AND created_at >= ?",
                    Double.class, p, tenantId, since);
            return v;
        } catch (Exception ex) {  // noqa: BLE001
            return null;
        }
    }

    /** 某基模最近一次收尾扫描任务。 */
    @Operation(summary = "最近收尾扫描任务")
    @GetMapping("/base-models/{id}/asset-scan-task")
    public Result<Map<String, Object>> latestScan(@PathVariable Long id) {
        return Result.ok(scanTaskRepository.findLatestByModel(id).map(this::toTask).orElse(null));
    }

    /** 基模扫描任务历史（过程痕迹，含每次报告 URI）。 */
    @Operation(summary = "基模扫描任务历史")
    @GetMapping("/base-models/{id}/asset-scan-tasks")
    public Result<List<Map<String, Object>>> scanTaskHistory(
            @PathVariable Long id,
            @RequestParam(defaultValue = "20") int limit) {
        return Result.ok(scanTaskRepository.listByModel(id, limit).stream()
                .map(this::toTask).toList());
    }

    /** 某扫描任务的聚合报告（历史版本，过程痕迹）。 */
    @Operation(summary = "扫描任务报告")
    @GetMapping("/model-asset-scan-tasks/{id}/report")
    public Result<Map<String, Object>> scanTaskReport(@PathVariable Long id) {
        return Result.ok(scanDetailService.scanTaskReport(id));
    }

    /** 收尾扫描任务详情。 */
    @Operation(summary = "收尾扫描任务详情")
    @GetMapping("/model-asset-scan-tasks/{id}")
    public Result<Map<String, Object>> scanTask(@PathVariable Long id) {
        ModelAssetScanTask t = scanTaskRepository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.SCAN_TASK_NOT_FOUND, "扫描任务不存在: " + id));
        return Result.ok(toTask(t));
    }

    private Map<String, Object> toVariant(ModelAssetVariant v) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", v.getId());
        m.put("baseModelId", v.getBaseModelId());
        m.put("revision", v.getRevision());
        m.put("variant", v.getVariant());
        m.put("storagePrefix", v.getStoragePrefix());
        m.put("entryPath", v.getEntryPath());
        m.put("entryDigest", v.getEntryDigest());
        m.put("parentModelName", parentModelName(v));
        m.put("downloadUri", downloadUri(v));
        m.put("displayName", variantDisplayName(v));
        m.put("assetKind", variantAssetKind(v));
        m.put("recommended", variantRecommended(v));
        m.put("sizeBytes", v.getSizeBytes() != null ? v.getSizeBytes() : scanDetailService.sizeBytes(v));
        m.put("status", v.getStatus() == null ? null : v.getStatus().wire());
        m.put("disposition", v.getDisposition());
        m.put("role", v.getRole());
        m.put("schedulable", v.schedulable());
        m.put("architecture", v.getArchitectureJson());
        m.put("quantization", v.getQuantizationJson());
        m.put("license", v.getLicenseJson());
        m.put("provenance", v.getProvenanceJson());
        m.put("compatibility", v.getCompatibilityJson());
        m.put("security", v.getSecurityJson());
        m.put("checks", v.getChecksJson());
        m.put("error", v.getErrorJson());
        m.put("reportUri", v.getReportUri());
        m.put("errorMessage", v.getErrorMessage());
        m.put("reason", v.getReasonJson());
        m.put("awaitingAck", v.awaitingAck());
        m.put("ackedAt", v.getAckedAt());
        m.put("ackedBy", v.getAckedBy());
        m.put("ackNote", v.getAckNote());
        m.put("createdAt", v.getCreatedAt());
        m.put("updatedAt", v.getUpdatedAt());
        return m;
    }

    /** 从基模标签读取父模型（如 Viggle 的 base_model:Qwen/...）；组件/独立模型返回 null。 */
    private String parentModelName(ModelAssetVariant v) {
        if (v.getBaseModelId() == null) {
            return null;
        }
        return baseModelRepository.findById(v.getBaseModelId())
                .map(model -> model.getTags() == null ? null : model.getTags().stream()
                        .filter(tag -> tag != null && tag.startsWith("base_model:adapter:"))
                        .map(tag -> tag.substring("base_model:adapter:".length()))
                        .filter(name -> !name.isBlank())
                        .findFirst().orElse(null))
                .orElse(null);
    }

    private static String variantDisplayName(ModelAssetVariant v) {
        String name = v.getVariant() == null ? "" : v.getVariant();
        String lower = name.toLowerCase();
        if (lower.equals("model")) return "主权重";
        if (lower.equals("default")) return "默认变体";
        if (lower.startsWith("sd_xl_base_1.0_0.9vae")) return "SDXL Base 1.0 · 0.9 VAE";
        if (lower.startsWith("sd_xl_base_1.0")) return "SDXL Base 1.0";
        if (lower.startsWith("vae_1_0")) return "VAE 1.0";
        if (lower.equals("vae")) return "VAE";
        if (lower.equals("unet")) return "UNet";
        if (lower.equals("text_encoder")) return "Text Encoder";
        if (lower.equals("text_encoder_2")) return "Text Encoder 2";
        return name.replace('_', ' ').replace('-', ' ').trim();
    }

    private static String variantAssetKind(ModelAssetVariant v) {
        String name = v.getVariant() == null ? "" : v.getVariant().toLowerCase();
        if ("component".equalsIgnoreCase(v.getRole())) return "component";
        if (name.contains("lora") || name.contains("adapter")) return "adapter";
        if (name.startsWith("sd_xl_base_1.0")) return "base";
        if (name.contains("vae") || name.equals("unet") || name.startsWith("text_encoder")
                || name.contains("tokenizer") || name.contains("optimizer")) return "auxiliary";
        if (v.getEntryPath() != null || "model".equals(name) || "default".equals(name)) return "base";
        return "other";
    }

    private static boolean variantRecommended(ModelAssetVariant v) {
        if (!"base".equals(variantAssetKind(v)) || v.getEntryPath() == null) return false;
        String name = v.getVariant() == null ? "" : v.getVariant().toLowerCase();
        return name.contains("base") && !name.contains("vae") && !name.contains("lora");
    }

    private static String downloadUri(ModelAssetVariant v) {
        if (v.getStoragePrefix() == null || v.getEntryPath() == null
                || v.getEntryPath().isBlank()) {
            return null;
        }
        String prefix = v.getStoragePrefix().endsWith("/")
                ? v.getStoragePrefix() : v.getStoragePrefix() + "/";
        return prefix + v.getEntryPath().replaceAll("^/+", "");
    }

    private static String operatorName() {
        UserContext user = UserContext.get();
        return user == null || user.getUsername() == null ? "system" : user.getUsername();
    }

    private static Long parseUserId(String userId) {
        if (userId == null || userId.isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(userId);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private Map<String, Object> toTask(ModelAssetScanTask t) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", t.getId());
        m.put("baseModelId", t.getBaseModelId());
        m.put("revision", t.getRevision());
        m.put("storagePrefix", t.getStoragePrefix());
        m.put("status", t.getStatus() == null ? null : t.getStatus().wire());
        m.put("progress", t.getProgress());
        m.put("retryCount", t.getRetryCount());
        m.put("errorMessage", t.getErrorMessage());
        m.put("summary", t.getSummaryJson());
        m.put("reportUri", t.getReportUri());
        m.put("startedAt", t.getStartedAt());
        m.put("finishedAt", t.getFinishedAt());
        return m;
    }
}
