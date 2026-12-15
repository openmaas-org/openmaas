package com.maas.basemodel.app.support;

import com.maas.common.core.tenant.TenantContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** 基模资产事件追加：写入 model_asset_variant_event（失败不影响主流程）。 */
@Component
public class ModelAssetEventPort {

    private final JdbcTemplate jdbcTemplate;

    public ModelAssetEventPort(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /** 追加事件（taskId/variant 可空：任务级或变体级），eventId 自动生成。 */
    public void append(Long taskId, String variant, String event, String fromWire, String toWire,
                       String operator, String detail) {
        append(taskId, variant, event, fromWire, toWire, operator, detail, null,
                com.baomidou.mybatisplus.core.toolkit.IdWorker.getIdStr());
    }

    /** 追加事件（指定幂等 eventId；重复忽略）。 */
    public void append(Long taskId, String variant, String event, String fromWire, String toWire,
                       String operator, String detail, String eventId) {
        append(taskId, variant, event, fromWire, toWire, operator, detail, null, eventId);
    }

    /** 追加事件（含阶段 phase；重复忽略）。 */
    public void append(Long taskId, String variant, String event, String fromWire, String toWire,
                       String operator, String detail, String phase, String eventId) {
        try {
            jdbcTemplate.update(
                    "INSERT INTO model_asset_variant_event "
                            + "(id, tenant_id, task_id, variant, event, from_wire, to_wire, operator, detail, phase, event_id, created_at) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, now()) ON CONFLICT DO NOTHING",
                    com.baomidou.mybatisplus.core.toolkit.IdWorker.getId(),
                    TenantContext.getTenantId(), taskId, variant, event, fromWire, toWire, operator, detail,
                    phase, eventId);
        } catch (Exception ex) {  // noqa: BLE001
            org.slf4j.LoggerFactory.getLogger(getClass())
                    .warn("[ASSET EVENT] append failed task={} event={}: {}", taskId, event, ex.getMessage());
        }
    }
}
