/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.app.service;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.tenant.TenantContext;
import com.maas.dataset.domain.entity.Dataset;
import com.maas.dataset.domain.port.DatasetFileStorage;
import com.maas.dataset.domain.repository.DatasetRepository;
import com.maas.dataset.domain.vo.StoredObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.io.InputStream;

/**
 * 数据集上传与校验应用服务（app 层）。
 *
 * <p>分层：app。编排「上传 → 落 MinIO → 触发异步校验」；文件 IO 通过 domain 端口完成。
 * 校验（下载对象 + 解析）耗时长，交由 {@link DatasetValidationRunner} 在独立线程池执行，
 * 请求立即返回 {@code validating} 状态，前端轮询至 available/invalid。</p>
 */
@Service
public class DatasetUploadService {

    private static final Logger log = LoggerFactory.getLogger(DatasetUploadService.class);

    private final DatasetRepository datasetRepository;
    private final DatasetFileStorage fileStorage;
    private final DatasetValidationRunner validationRunner;
    private final boolean asyncValidate;
    private final String datasetPrefix;

    public DatasetUploadService(DatasetRepository datasetRepository,
                                DatasetFileStorage fileStorage,
                                DatasetValidationRunner validationRunner,
                                @Value("${maas.dataset.validate.async:true}") boolean asyncValidate,
                                @Value("${maas.storage.dataset-prefix:datasets}") String datasetPrefix) {
        this.datasetRepository = datasetRepository;
        this.fileStorage = fileStorage;
        this.validationRunner = validationRunner;
        this.asyncValidate = asyncValidate;
        this.datasetPrefix = datasetPrefix;
    }

    /**
     * 上传文件并校验：created/available/invalid → uploading → validating → available/invalid。
     *
     * @param id          数据集 ID
     * @param filename    原始文件名（可为空，按格式补默认名）
     * @param data        文件流（由本方法消费，调用方负责关闭）
     * @param size        字节数
     * @param contentType 内容类型，可空
     * @return 更新后的数据集
     */
    @Transactional
    public Dataset upload(Long id, String filename, InputStream data, long size, String contentType) {
        Dataset dataset = requireDataset(id);
        dataset.markUploading();
        datasetRepository.update(dataset);

        StoredObject stored = fileStorage.store(buildObjectKey(dataset, filename), data, size, contentType);
        log.debug("[SERVICE] uploadDataset datasetId={} objectKey={} size={} checksum={}",
                dataset.getId(), stored.uri(), stored.size(), stored.checksum());
        dataset.markUploaded(stored.uri(), stored.size(), stored.checksum());
        datasetRepository.update(dataset);
        runOrScheduleValidation(dataset);
        return dataset;
    }

    /**
     * 重新校验已上传文件（异步）。
     *
     * @param id 数据集 ID
     * @return 立即返回的数据集（状态 validating）
     * @throws BizException 未上传文件时返回 40000
     */
    @Transactional
    public Dataset validate(Long id) {
        Dataset dataset = requireDataset(id);
        if (dataset.getStorageUri() == null || dataset.getStorageUri().isBlank()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "尚未上传文件，无法校验");
        }
        dataset.markValidating();
        datasetRepository.update(dataset);
        log.debug("[SERVICE] validateDataset datasetId={} storageUri={}",
                dataset.getId(), dataset.getStorageUri());
        runOrScheduleValidation(dataset);
        return dataset;
    }

    /**
     * 执行或调度校验：默认异步（独立线程池、提交后触发）；开关关闭时同步执行（测试/回退）。
     */
    private void runOrScheduleValidation(Dataset dataset) {
        if (!asyncValidate) {
            validationRunner.validateNow(dataset);
            return;
        }
        long tenantId = TenantContext.getTenantId();
        Runnable task = () -> validationRunner.runAsync(dataset.getId(), tenantId);
        // 事务提交后触发，避免任务先于状态提交读到旧值
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    task.run();
                }
            });
        } else {
            task.run();
        }
    }

    /** 对象键：{prefix}/tenant-{tenantId}/{id}/v{version}/{filename}。 */
    private String buildObjectKey(Dataset dataset, String filename) {
        // 语义化路径：datasets/tenant-<tid>/<repoSlug>/v<version>/<filename>
        return datasetPrefix + "/tenant-" + TenantContext.getTenantId()
                + "/" + com.maas.dataset.app.support.DatasetPaths.slug(dataset)
                + "/v" + dataset.getVersion()
                + "/" + safeFilename(filename, dataset);
    }

    /** 取文件名 basename，去除路径与非法字符；为空时按格式生成默认名。 */
    private String safeFilename(String filename, Dataset dataset) {
        String name = filename == null ? "" : filename.replace('\\', '/');
        int slash = name.lastIndexOf('/');
        if (slash >= 0) {
            name = name.substring(slash + 1);
        }
        name = name.replaceAll("[^A-Za-z0-9._-]", "_");
        if (name.isBlank()) {
            String ext = dataset.getFormat() == null ? "jsonl" : dataset.getFormat().wire();
            return "data." + ext;
        }
        return name;
    }

    /** 加载数据集，不存在抛 40400。 */
    private Dataset requireDataset(Long id) {
        return datasetRepository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.DATASET_NOT_FOUND, "数据集不存在"));
    }
}
