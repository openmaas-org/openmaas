package com.maas.basemodel.domain.repository;

import com.maas.basemodel.domain.entity.ModelAssetScanTask;
import com.maas.basemodel.domain.vo.AssetScanStatus;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

/** 基模收尾扫描任务仓储端口。 */
public interface ModelAssetScanTaskRepository {

    Optional<ModelAssetScanTask> findById(Long id);

    /** 某基模某版本进行中（pending/running）任务。 */
    Optional<ModelAssetScanTask> findActive(Long baseModelId, String revision);

    /** 某基模最近任务。 */
    Optional<ModelAssetScanTask> findLatestByModel(Long baseModelId);

    /** 按基模列出扫描任务历史（按创建时间倒序，最多 limit 条）。 */
    List<ModelAssetScanTask> listByModel(Long baseModelId, int limit);

    List<ModelAssetScanTask> findByStatus(AssetScanStatus status);

    ModelAssetScanTask save(ModelAssetScanTask task);

    void update(ModelAssetScanTask task);

    int casUpdate(Long id, String expectedWire, int expectedVersion, java.util.Map<String, Object> sets);

    List<ModelAssetScanTask> listRunningStartedBefore(OffsetDateTime cutoff, int limit);

    List<ModelAssetScanTask> listFailedFinishedBefore(OffsetDateTime cutoff, int limit);

    List<ModelAssetScanTask> listTerminalBefore(OffsetDateTime cutoff, int limit);

    /** 逻辑删除（保留清理）。 */
    int logicDeleteByIds(List<Long> ids);
}
