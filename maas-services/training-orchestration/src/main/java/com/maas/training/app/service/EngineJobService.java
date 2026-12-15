/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.app.service;

import com.maas.training.infrastructure.persistence.mapper.EngineJobMapper;
import com.maas.training.infrastructure.persistence.po.EngineJobPO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.Optional;

/**
 * 引擎作业（节点侧作业容器）只读详情：node-agent 上报落库、控制面查询。分层：app/service。
 */
@Service
public class EngineJobService {

    private static final Logger log = LoggerFactory.getLogger(EngineJobService.class);

    private final EngineJobMapper mapper;

    public EngineJobService(EngineJobMapper mapper) {
        this.mapper = mapper;
    }

    /**
     * 幂等 upsert 节点上报的引擎作业信息（首次插入补 created_at/started_at，终态补 finished_at）。
     *
     * @param engineJobId   节点作业 ID
     * @param trainingJobId 训练任务 ID（可空）
     * @param nodeId        节点 ID
     * @param image         运行时镜像
     * @param containerId   容器 ID
     * @param status        容器状态（running/exited/...）
     * @param exitCode      退出码（可空）
     */
    public void upsert(String engineJobId, Long trainingJobId, String nodeId, String image,
                       String containerId, String status, Integer exitCode) {
        if (engineJobId == null || engineJobId.isBlank()) {
            return;
        }
        OffsetDateTime now = OffsetDateTime.now();
        EngineJobPO existing = mapper.selectById(engineJobId);
        EngineJobPO po = existing == null ? new EngineJobPO() : existing;
        po.setEngineJobId(engineJobId);
        if (existing == null) {
            po.setCreatedAt(now);
            po.setTenantId(0L);
        }
        if (trainingJobId != null) {
            po.setTrainingJobId(trainingJobId);
        }
        if (nodeId != null) {
            po.setNodeId(nodeId);
        }
        if (image != null) {
            po.setImage(image);
        }
        if (containerId != null) {
            po.setContainerId(containerId);
        }
        if (status != null) {
            po.setStatus(status);
        }
        if (exitCode != null) {
            po.setExitCode(exitCode);
        }
        if ("running".equalsIgnoreCase(status) && po.getStartedAt() == null) {
            po.setStartedAt(now);
        }
        if (status != null && !"running".equalsIgnoreCase(status) && !"created".equalsIgnoreCase(status)) {
            po.setFinishedAt(now);
        }
        po.setUpdatedAt(now);
        if (existing == null) {
            mapper.insert(po);
        } else {
            mapper.updateById(po);
        }
        log.info("[ENGINE JOB] upsert id={} node={} status={}", engineJobId, nodeId, status);
    }

    /**
     * 查询引擎作业详情。
     *
     * @param engineJobId 节点作业 ID
     * @return 详情（可空）
     */
    public Optional<EngineJobPO> find(String engineJobId) {
        return Optional.ofNullable(mapper.selectById(engineJobId));
    }
}
