/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.app.service;

import com.maas.common.core.tenant.TenantContext;
import com.maas.dataset.domain.entity.Dataset;
import com.maas.dataset.domain.port.DatasetFileStorage;
import com.maas.dataset.domain.repository.DatasetRepository;
import com.maas.dataset.domain.vo.DataFormat;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

/**
 * 数据集校验执行器：从对象存储读回文件并校验，回写最终状态（available/invalid）。
 *
 * <p>分层：app。既支持同步（测试/开关关闭，在调用方事务内执行），
 * 也支持异步（默认，独立有界线程池，避免大文件下载/校验阻塞 HTTP 连接）。</p>
 */
@Service
public class DatasetValidationRunner {

    private static final Logger log = LoggerFactory.getLogger(DatasetValidationRunner.class);

    private final DatasetRepository datasetRepository;
    private final DatasetFileStorage fileStorage;
    private final DatasetValidationService validationService;
    private final TransactionTemplate transactionTemplate;

    public DatasetValidationRunner(DatasetRepository datasetRepository,
                                   DatasetFileStorage fileStorage,
                                   DatasetValidationService validationService,
                                   PlatformTransactionManager transactionManager) {
        this.datasetRepository = datasetRepository;
        this.fileStorage = fileStorage;
        this.validationService = validationService;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    /**
     * 异步校验：独立事务中读取存储内容并回写最终状态。
     *
     * @param datasetId 数据集 ID
     * @param tenantId  租户 ID（异步线程无请求上下文，需显式传入）
     */
    @Async("datasetValidationExecutor")
    public void runAsync(Long datasetId, long tenantId) {
        TenantContext.set(tenantId);
        try {
            transactionTemplate.executeWithoutResult(status ->
                    datasetRepository.findById(datasetId).ifPresent(this::apply));
        } catch (Exception ex) {
            log.warn("[SERVICE] async validate failed datasetId={} error={}", datasetId, ex.getMessage());
        } finally {
            TenantContext.clear();
        }
    }

    /**
     * 同步校验：在调用方事务内执行（开关关闭/测试用）。
     *
     * @param dataset 数据集（须已设置 storageUri）
     */
    public void validateNow(Dataset dataset) {
        apply(dataset);
    }

    /** 读取存储内容执行校验并回写（须在事务内调用）。 */
    private void apply(Dataset dataset) {
        if (dataset.getStorageUri() == null || dataset.getStorageUri().isBlank()) {
            return;
        }
        try (InputStream in = fileStorage.openByUri(dataset.getStorageUri())) {
            DatasetValidationService.ValidationResult result;
            if (dataset.getFormat() == DataFormat.PARQUET) {
                // Parquet 需本地可 seek 文件：下载到临时文件后读 footer 统计
                java.io.File tmp = java.io.File.createTempFile("ds-validate-", ".parquet");
                try {
                    Files.copy(in, tmp.toPath(), StandardCopyOption.REPLACE_EXISTING);
                    result = validationService.validateParquet(tmp);
                } finally {
                    tmp.delete();
                }
            } else {
                result = validationService.validate(dataset.getFormat(), in);
            }
            if (result.valid()) {
                dataset.markAvailable(result.rowCount());
            } else {
                dataset.markInvalid();
            }
        } catch (IOException ex) {
            dataset.markInvalid();
            log.warn("[SERVICE] validateDataset failed datasetId={} error={}", dataset.getId(), ex.getMessage());
        }
        datasetRepository.update(dataset);
        log.debug("[SERVICE] validateDataset result datasetId={} status={} rowCount={}",
                dataset.getId(), dataset.getStatus(), dataset.getRowCount());
    }
}
