/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.scheduler.app.service;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.tenant.TenantContext;
import com.maas.common.web.security.UserContext;
import com.maas.scheduler.app.port.GpuCommandSender;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * GPU 进程终止：严格门控（权限在控制层）、仅允许该卡运行分配内的 PID，并写审计事件。
 *
 * <p>安全：全局开关、禁止 pid<=1、PID 必须属于该 (node, device) 的 running 分配；失败均拒绝。</p>
 */
@Service
public class GpuKillService {

    private static final Logger log = LoggerFactory.getLogger(GpuKillService.class);

    private final JdbcTemplate jdbc;
    private final GpuCommandSender sender;
    private final boolean enabled;

    public GpuKillService(JdbcTemplate jdbc, GpuCommandSender sender,
                          @Value("${maas.gpu.kill.enabled:true}") boolean enabled) {
        this.jdbc = jdbc;
        this.sender = sender;
        this.enabled = enabled;
    }

    /**
     * 终止指定 GPU 上的进程。
     *
     * @param nodeId      节点
     * @param deviceIndex 卡序号
     * @param pids        进程 PID 列表
     * @param signal      信号（TERM/KILL）
     * @return 是否成功下发（节点在线）
     */
    public boolean kill(String nodeId, int deviceIndex, List<Long> pids, String signal) {
        if (!enabled) {
            throw new BizException(ErrorCode.INVALID_PARAM, "进程终止已禁用");
        }
        if (pids == null || pids.isEmpty()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "PID 不能为空");
        }
        List<Long> allowed = jdbc.query(
                "SELECT unnest(pids) FROM gpu.gpu_device WHERE node_id=? AND device_index=? AND pids IS NOT NULL",
                (rs, i) -> rs.getLong(1), nodeId, deviceIndex);
        for (Long pid : pids) {
            if (pid == null || pid <= 1) {
                throw new BizException(ErrorCode.INVALID_PARAM, "非法 PID: " + pid);
            }
            if (!allowed.contains(pid)) {
                throw new BizException(ErrorCode.INVALID_PARAM, "PID 不属于该 GPU 的运行分配: " + pid);
            }
        }
        String sig = signal == null || signal.isBlank() ? "TERM" : signal.toUpperCase();
        boolean sent = sender.killProcess(nodeId, deviceIndex, pids, sig);
        audit(nodeId, deviceIndex, pids, sig, sent);
        return sent;
    }

    /** 写审计事件（gpu_event type=kill）。 */
    private void audit(String nodeId, int deviceIndex, List<Long> pids, String signal, boolean sent) {
        UserContext ctx = UserContext.get();
        String actor = ctx == null ? "api" : (ctx.getUsername() == null ? ctx.getUserId() : ctx.getUsername());
        String reason = "signal=" + signal + " pids=" + pids + " sent=" + sent;
        try {
            jdbc.update("INSERT INTO gpu.gpu_event (id, tenant_id, type, allocation_id, node_id, device_index,"
                            + " actor, reason, detail_json, created_at)"
                            + " VALUES (?, ?, 'kill', NULL, ?, ?, ?, ?, NULL, now())",
                    com.baomidou.mybatisplus.core.toolkit.IdWorker.getId(), TenantContext.getTenantId(),
                    nodeId, deviceIndex, actor, reason);
        } catch (Exception ex) {  // noqa: BLE001
            log.warn("[GPU KILL] audit failed node={}: {}", nodeId, ex.getMessage());
        }
        log.warn("[GPU KILL] actor={} node={} dev={} pids={} signal={} sent={}", actor, nodeId, deviceIndex,
                pids, signal, sent);
    }
}
