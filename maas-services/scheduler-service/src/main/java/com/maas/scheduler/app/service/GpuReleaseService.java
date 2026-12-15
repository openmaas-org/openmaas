/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.scheduler.app.service;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.tenant.TenantContext;
import com.maas.scheduler.adapter.web.dto.GpuResponses;
import com.maas.scheduler.app.port.RuntimeReleaseClient;
import com.maas.scheduler.app.support.Ids;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * GPU 手动释放服务（M2-④）。
 *
 * <p>分层：app。幂等：非 running 直接返回；超时/失败经客户端重试后置
 * ``manual-unconfirmed`` 并记事件告警。</p>
 */
@Service
public class GpuReleaseService {

    private static final Logger log = LoggerFactory.getLogger(GpuReleaseService.class);

    private final JdbcTemplate jdbc;
    private final GpuPolicyService policyService;
    private final RuntimeReleaseClient releaseClient;
    private final GpuQueryService queryService;

    public GpuReleaseService(JdbcTemplate jdbc, GpuPolicyService policyService,
                            RuntimeReleaseClient releaseClient, GpuQueryService queryService) {
        this.jdbc = jdbc;
        this.policyService = policyService;
        this.releaseClient = releaseClient;
        this.queryService = queryService;
    }

    /**
     * 手动释放指定分配。
     *
     * @param id 分配 ID
     * @return 释放后的分配视图
     * @throws BizException 不存在 40400；训练未开启释放 40000
     */
    @Transactional
    public GpuResponses.AllocationView release(Long id) {
        long tenantId = TenantContext.getTenantId();
        GpuResponses.AllocationView view = queryService.allocation(id);
        if (view == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "GPU 分配记录不存在");
        }
        if (!"running".equals(view.status())) {
            log.info("[GPU RELEASE] id={} already {} (idempotent)", id, view.status());
            return view;
        }
        String runtimeType = view.runtimeType();
        if ("model-trainer".equals(runtimeType)
                && !policyService.effective("runtime", "model-trainer").unfreeTraining()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "训练任务释放未启用（unfree_training=false）");
        }
        String taskId = view.taskId();
        boolean ok = releaseClient.release(runtimeType, taskId);
        String reason = ok ? "manual" : "manual-unconfirmed";
        jdbc.update("UPDATE gpu.gpu_allocation SET status='released', released_at=now(),"
                + " updated_at=now(), reason=? WHERE tenant_id=? AND id=?", reason, tenantId, id);
        jdbc.update("INSERT INTO gpu.gpu_event (id, tenant_id, type, allocation_id, node_id,"
                        + " device_index, actor, reason, created_at)"
                        + " VALUES (?, ?, 'manual_release', ?, ?, ?, 'manual', ?, now())",
                Ids.next(), tenantId, id, view.nodeId(),
                view.deviceIndexes().isEmpty() ? null : view.deviceIndexes().get(0), reason);
        if (!ok) {
            log.warn("[GPU RELEASE] id={} taskId={} unconfirmed after retries", id, taskId);
        } else {
            log.info("[GPU RELEASE] id={} runtimeType={} taskId={} released", id, runtimeType, taskId);
        }
        updateDeviceStateUnloaded(tenantId, view.nodeId(), view.deviceIndexes());
        return queryService.allocation(id);
    }

    /** 无剩余运行分配时把卡置为 unloaded。 */
    private void updateDeviceStateUnloaded(long tenantId, String nodeId, java.util.List<Integer> indexes) {
        for (Integer index : indexes) {
            Integer running = jdbc.queryForObject(
                    "SELECT count(*) FROM gpu.gpu_allocation WHERE tenant_id=? AND node_id=?"
                            + " AND status='running' AND ? = ANY(device_indexes)",
                    Integer.class, tenantId, nodeId, index);
            if (running == null || running == 0) {
                jdbc.update("UPDATE gpu.gpu_device SET state='unloaded', updated_at=now()"
                        + " WHERE tenant_id=? AND node_id=? AND device_index=?", tenantId, nodeId, index);
            }
        }
    }
}
