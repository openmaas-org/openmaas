/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.eval.app.service;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.result.PageResult;
import com.maas.eval.app.dto.EvalSetCreateCmd;
import com.maas.eval.domain.entity.EvalSet;
import com.maas.eval.domain.port.DatasetCatalogClient;
import com.maas.eval.domain.repository.EvalSetRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 金标集写/读服务。 */
@Service
public class EvalSetService {

    private final EvalSetRepository repository;
    private final DatasetCatalogClient datasetCatalogClient;

    public EvalSetService(EvalSetRepository repository, DatasetCatalogClient datasetCatalogClient) {
        this.repository = repository;
        this.datasetCatalogClient = datasetCatalogClient;
    }

    /**
     * 注册金标集。
     *
     * @param cmd 命令
     * @return 新建金标集
     * @throws BizException 同 code+version 已存在 40900
     */
    @Transactional
    public EvalSet create(EvalSetCreateCmd cmd) {
        int version = cmd.version() == null ? 1 : cmd.version();
        repository.findByCodeAndVersion(cmd.code(), version).ifPresent(existing -> {
            throw new BizException(ErrorCode.DATA_CONFLICT, "同 code+version 金标集已存在");
        });
        String storageUri = cmd.storageUri();
        String checksum = cmd.checksum();
        if (cmd.datasetId() != null) {
            DatasetCatalogClient.DatasetItem dataset = datasetCatalogClient.require(cmd.datasetId());
            if (!"available".equalsIgnoreCase(dataset.status())) {
                throw new BizException(ErrorCode.CATALOG_ITEM_UNAVAILABLE,
                        "数据集不可用（status=" + dataset.status() + "）");
            }
            if ("block".equalsIgnoreCase(dataset.scanDisposition())
                    || "quarantine".equalsIgnoreCase(dataset.scanDisposition())) {
                throw new BizException(ErrorCode.CATALOG_ITEM_UNAVAILABLE,
                        "数据集扫描处置为 " + dataset.scanDisposition() + "，不能作为评测集");
            }
            if (dataset.storageUri() == null || dataset.storageUri().isBlank()) {
                throw new BizException(ErrorCode.CATALOG_ITEM_UNAVAILABLE,
                        "数据集缺少存储地址: " + cmd.datasetId());
            }
            storageUri = dataset.storageUri();
            if (checksum == null || checksum.isBlank()) {
                checksum = dataset.checksum();
            }
        }
        if (storageUri == null || storageUri.isBlank()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "datasetId 与 storageUri 至少填写一项");
        }
        EvalSet set = new EvalSet();
        set.setCode(cmd.code());
        set.setName(cmd.name());
        set.setTaskType(cmd.taskType());
        set.setVersion(version);
        set.setRowCount(cmd.rowCount());
        set.setDatasetId(cmd.datasetId());
        set.setStorageUri(storageUri);
        set.setChecksum(checksum);
        set.setStatus("active");
        return repository.save(set);
    }

    /** 分页查询。 */
    public PageResult<EvalSet> page(String keyword, long page, long size) {
        return repository.page(keyword, page, size);
    }

    /** 详情。 */
    public EvalSet detail(Long id) {
        return repository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "金标集不存在"));
    }
}
