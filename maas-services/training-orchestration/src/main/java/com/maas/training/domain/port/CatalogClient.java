/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.domain.port;

/**
 * 基模/数据集目录服务端口（跨服务引用校验）。
 *
 * <p>分层：domain 定义端口，infrastructure 通过 HTTP 调用 base-model-service /
 * dataset-service 实现。</p>
 */
public interface CatalogClient {

    /**
     * 目录项。
     *
     * @param kind       类型: base_model / dataset
     * @param id         对象 ID
     * @param name       名称
     * @param status     状态
     * @param storageUri 存储地址（基模 modelUri / 数据集 storageUri），可空
     */
    record CatalogItem(String kind, Long id, String name, String status, String storageUri,
                       String modality, String taskType) {

        /** 兼容构造（无模态/任务类型）。 */
        public CatalogItem(String kind, Long id, String name, String status, String storageUri) {
            this(kind, id, name, status, storageUri, null, null);
        }
    }

    /**
     * 查询基模；不存在抛业务异常 40400。
     *
     * @param id 基模 ID
     * @return 目录项
     */
    CatalogItem requireBaseModel(Long id);

    /**
     * 查询数据集；不存在抛业务异常 40400。
     *
     * @param id 数据集 ID
     * @return 目录项
     */
    CatalogItem requireDataset(Long id);

    /**
     * 查询数据集子集（dataset_subset）；不属于该数据集时返回 null。
     *
     * @param datasetId 数据集 ID
     * @param subsetId  子集 ID
     * @return 目录项（storageUri=物化前缀 materialized_uri，可能为空=未物化）
     */
    CatalogItem requireDatasetSubset(Long datasetId, Long subsetId);

    /**
     * 解析训练版本 split。
     *
     * @param trainingVersionId 训练版本 ID
     * @param split             split 名称
     * @return split 目录 URI
     */
    TrainingSplit requireTrainingSplit(Long trainingVersionId, String split);

    /** 查询训练版本泄漏计数。 */
    TrainingLeakage requireTrainingLeakage(Long trainingVersionId);

    /** 训练版本 split 信息。 */
    record TrainingSplit(String uri, Long rowCount, String checksum) {
    }

    /** 训练版本泄漏计数。 */
    record TrainingLeakage(long fileDuplicates, long rowDuplicates) {
    }

    /**
     * 查询基座模型变体；不存在或不可调度抛业务异常 42202。
     *
     * @param baseModelId 基模 ID
     * @param variant     变体 key（与 ModelAssetVariant.variant 一致）
     * @return 目录项（storageUri=变体存储前缀）
     */
    CatalogItem requireVariant(Long baseModelId, String variant);
}
