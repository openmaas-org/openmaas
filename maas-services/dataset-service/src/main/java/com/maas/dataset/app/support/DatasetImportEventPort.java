package com.maas.dataset.app.support;

import com.maas.common.task.lifecycle.TaskEventPort;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.maas.common.core.tenant.TenantContext;

/** 数据集导入事件追加：写入 dataset_import_task_event（幂等 eventId 依赖唯一索引可后续补）。 */
@Component
public class DatasetImportEventPort implements TaskEventPort {

    private static final Logger log = LoggerFactory.getLogger(DatasetImportEventPort.class);

    private final JdbcTemplate jdbcTemplate;
    private volatile boolean enabled = true;

    public DatasetImportEventPort(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @PostConstruct
    void init() {
        log.info("[DATASET EVENT] port ready");
    }

    @Override
    public void append(long taskId, String event, String fromWire, String toWire,
                       String operator, String detail, String eventId) {
        if (!enabled) {
            return;
        }
        try {
            jdbcTemplate.update(
                    "INSERT INTO dataset_import_task_event "
                            + "(id, tenant_id, task_id, event, from_wire, to_wire, operator, detail, event_id, created_at) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, now())",
                    nextId(), TenantContext.getTenantId(), taskId, event, fromWire, toWire, operator, detail, eventId);
        } catch (Exception ex) {  // noqa: BLE001 - 事件失败不影响主流程
            log.warn("[DATASET EVENT] append failed task={} event={}: {}", taskId, event, ex.getMessage());
        }
    }

    private static long nextId() {
        return com.baomidou.mybatisplus.core.toolkit.IdWorker.getId();
    }
}
