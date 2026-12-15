package com.maas.basemodel.domain.repository;

import com.maas.basemodel.domain.entity.ModelAssetVariant;

import java.util.List;
import java.util.Optional;

/** 基模变体资产仓储端口。 */
public interface ModelAssetVariantRepository {

    Optional<ModelAssetVariant> findById(Long id);

    Optional<ModelAssetVariant> findByKey(Long baseModelId, String revision, String variant);

    List<ModelAssetVariant> listByModel(Long baseModelId, String revision, int limit);

    /** 按基模 ID 批量查询变体（用于列表汇总）。 */
    List<ModelAssetVariant> listByModelIds(List<Long> baseModelIds);

    /**
     * 变体大小为空（待回填）的变体。
     *
     * @param limit 上限
     * @return 变体列表
     */
    List<ModelAssetVariant> listBySizeNull(int limit);

    /** 查询某基模可调度的变体（ready，或 warn 且已 ack）。 */
    List<ModelAssetVariant> listSchedulableByModel(Long baseModelId, String revision);

    ModelAssetVariant save(ModelAssetVariant variant);

    void update(ModelAssetVariant variant);

    int casUpdate(Long id, String expectedWire, int expectedVersion, java.util.Map<String, Object> sets);

    /** 扫描对账：软删除该基模/修订下本次报告未出现的变体（返回删除数量）。 */
    int deleteMissing(Long baseModelId, String revision, java.util.Collection<String> keepVariants);
}
