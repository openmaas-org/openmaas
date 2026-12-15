/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.app.service;

import com.maas.common.core.tenant.TenantContext;
import com.maas.compress.domain.entity.CompressionJob;
import com.maas.compress.domain.port.CatalogClient;
import com.maas.compress.domain.port.CompressCommandPort;
import com.maas.compress.domain.repository.CompressionJobRepository;
import com.maas.compress.domain.vo.CompressStatus;
import com.maas.compress.domain.vo.CompressTaskAssignment;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 压缩任务下发服务（app 层）。
 *
 * <p>分层：app。编排「选节点 → 组装 compressSpec → 下发」；无在线 compressor 时任务保持 pending，
 * 待 NODE_REGISTER 重派。</p>
 */
@Service
public class CompressJobDispatchService {

    private final CompressionJobRepository jobRepository;
    private final CatalogClient catalogClient;
    private final CompressCommandPort compressCommandPort;
    private final String artifactBucket;
    private final String artifactPrefix;

    public CompressJobDispatchService(CompressionJobRepository jobRepository,
                                      CatalogClient catalogClient,
                                      CompressCommandPort compressCommandPort,
                                      @Value("${maas.storage.artifact-bucket:maas-artifacts}") String artifactBucket,
                                      @Value("${maas.storage.artifact-prefix:compress}") String artifactPrefix) {
        this.jobRepository = jobRepository;
        this.catalogClient = catalogClient;
        this.compressCommandPort = compressCommandPort;
        this.artifactBucket = artifactBucket;
        this.artifactPrefix = artifactPrefix;
    }

    /**
     * 有在线 compressor 时把任务置 queued 并下发；否则保持 pending。
     *
     * @param job 任务
     */
    @Transactional
    public void dispatchIfCompressorOnline(CompressionJob job, boolean failFast) {
        String method = job.getMethod() == null ? null : job.getMethod().wire();
        if (!compressCommandPort.isCompressorOnline(TenantContext.getTenantId(), method)) {
            if (failFast) {
                throw new com.maas.common.core.exception.BizException(
                        com.maas.common.core.error.ErrorCode.INVALID_PARAM,
                        "当前无兼容压缩 worker，请先启用对应 worker: " + method);
            }
            return;
        }
        if (job.getStatus() == CompressStatus.PENDING) {
            job.markQueued();
            jobRepository.update(job);
        }
        assign(job);
    }

    /** 校验指定压缩方法均有在线兼容 worker。 */
    public void assertCompressorsOnline(java.util.Collection<String> methods) {
        long tenantId = TenantContext.getTenantId();
        for (String method : methods) {
            if (method == null || method.isBlank()) {
                continue;
            }
            if (!compressCommandPort.isCompressorOnline(tenantId, method)) {
                throw new com.maas.common.core.exception.BizException(
                        com.maas.common.core.error.ErrorCode.INVALID_PARAM,
                        "当前无兼容压缩 worker，请先启用对应 worker: " + method);
            }
        }
    }

    /** 向运行时下发取消。 */
    public void cancelRuntime(CompressionJob job, String reason) {
        compressCommandPort.cancelTask(job.getId().toString(), reason);
    }

    /**
     * 节点上线后重派当前租户所有 pending 任务。
     *
     * @param tenantId 租户 ID（仅日志）
     * @param nodeBackends 当前上线节点支持的方法；空表示兼容全部
     */
    @Transactional
    public void redispatchPending(long tenantId, List<String> nodeBackends) {
        for (CompressionJob job : jobRepository.findByStatus(CompressStatus.PENDING)) {
            String method = job.getMethod() == null ? null : job.getMethod().wire();
            boolean compatible = nodeBackends == null || nodeBackends.isEmpty()
                    || nodeBackends.stream().anyMatch(value -> value.equalsIgnoreCase(method));
            if (!compatible) {
                continue;
            }
            job.markQueued();
            jobRepository.update(job);
            assign(job);
        }
    }

    /**
     * 节点离线：在途 running 任务置 failed，允许重试。
     *
     * @param reason 失败原因
     */
    @Transactional
    public void failRunningOnNodeOffline(String reason) {
        for (CompressionJob job : jobRepository.findByStatus(CompressStatus.RUNNING)) {
            job.markFailed(reason);
            jobRepository.update(job);
        }
    }

    /** 组装并下发 compressSpec。 */
    private void assign(CompressionJob job) {
        CatalogClient.CatalogItem source = resolveSource(job);
        String calibrationUri = resolveCalibrationUri(job);
        CompressTaskAssignment assignment = new CompressTaskAssignment(
                job.getId().toString(), source.storageUri(), job.getMethod().wire(),
                job.getTargetQuant() == null ? null : job.getTargetQuant().wire(),
                calibrationUri, buildOutputUri(job), source.sizeBytes(), job.getConfigJson());
        compressCommandPort.assignCompressTask(assignment);
    }

    /** 解析源：优先源制品，其次源基模。 */
    private CatalogClient.CatalogItem resolveSource(CompressionJob job) {
        if (job.getSourceArtifactId() != null) {
            return catalogClient.requireArtifact(job.getSourceArtifactId());
        }
        return catalogClient.requireBaseModel(job.getSourceModelId());
    }

    /** 解析校准集地址；未指定返回 null。 */
    private String resolveCalibrationUri(CompressionJob job) {
        if (job.getCalibrationDatasetId() == null) {
            return null;
        }
        return catalogClient.requireDataset(job.getCalibrationDatasetId()).storageUri();
    }

    /** 产物输出前缀：s3://{bucket}/{prefix}/tenant-{tenantId}/{jobId}/。 */
    private String buildOutputUri(com.maas.compress.domain.entity.CompressionJob job) {
        return "s3://" + artifactBucket + "/" + artifactPrefix
                + "/tenant-" + TenantContext.getTenantId() + "/" + slug(job.getName(), job.getId()) + "/";
    }

    /** 语义化 slug：任务名（空格转 `-`，保留中文），空则 `job-<id>`。 */
    private static String slug(String name, Long id) {
        if (name == null || name.isBlank()) {
            return "job-" + id;
        }
        return name.trim().replaceAll("\\s+", "-");
    }
}
