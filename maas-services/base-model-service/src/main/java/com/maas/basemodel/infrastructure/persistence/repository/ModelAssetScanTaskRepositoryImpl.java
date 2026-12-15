package com.maas.basemodel.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.maas.basemodel.domain.entity.ModelAssetScanTask;
import com.maas.basemodel.domain.repository.ModelAssetScanTaskRepository;
import com.maas.basemodel.domain.vo.AssetScanStatus;
import com.maas.basemodel.infrastructure.persistence.converter.ModelAssetScanTaskConverter;
import com.maas.basemodel.infrastructure.persistence.mapper.ModelAssetScanTaskMapper;
import com.maas.basemodel.infrastructure.persistence.po.ModelAssetScanTaskPO;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

/** 基模收尾扫描任务仓储实现。 */
@Repository
public class ModelAssetScanTaskRepositoryImpl implements ModelAssetScanTaskRepository {

    private static final List<String> ACTIVE = List.of(AssetScanStatus.PENDING.wire(), AssetScanStatus.RUNNING.wire());
    private static final List<String> TERMINAL = List.of(AssetScanStatus.SUCCEEDED.wire(),
            AssetScanStatus.CANCELLED.wire(), AssetScanStatus.ABANDONED.wire());

    private final ModelAssetScanTaskMapper mapper;

    public ModelAssetScanTaskRepositoryImpl(ModelAssetScanTaskMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Optional<ModelAssetScanTask> findById(Long id) {
        return Optional.ofNullable(ModelAssetScanTaskConverter.toDomain(mapper.selectById(id)));
    }

    @Override
    public Optional<ModelAssetScanTask> findActive(Long baseModelId, String revision) {
        List<ModelAssetScanTaskPO> list = mapper.selectList(new LambdaQueryWrapper<ModelAssetScanTaskPO>()
                .eq(ModelAssetScanTaskPO::getBaseModelId, baseModelId)
                .eq(ModelAssetScanTaskPO::getRevision, revision)
                .in(ModelAssetScanTaskPO::getStatus, ACTIVE)
                .orderByDesc(ModelAssetScanTaskPO::getCreatedAt));
        return list.isEmpty() ? Optional.empty() : Optional.of(ModelAssetScanTaskConverter.toDomain(list.get(0)));
    }

    @Override
    public Optional<ModelAssetScanTask> findLatestByModel(Long baseModelId) {
        List<ModelAssetScanTaskPO> list = mapper.selectList(new LambdaQueryWrapper<ModelAssetScanTaskPO>()
                .eq(ModelAssetScanTaskPO::getBaseModelId, baseModelId)
                .orderByDesc(ModelAssetScanTaskPO::getCreatedAt).last("LIMIT 1"));
        return list.isEmpty() ? Optional.empty() : Optional.of(ModelAssetScanTaskConverter.toDomain(list.get(0)));
    }

    @Override
    public List<ModelAssetScanTask> listByModel(Long baseModelId, int limit) {
        List<ModelAssetScanTaskPO> list = mapper.selectList(new LambdaQueryWrapper<ModelAssetScanTaskPO>()
                .eq(ModelAssetScanTaskPO::getBaseModelId, baseModelId)
                .orderByDesc(ModelAssetScanTaskPO::getCreatedAt)
                .last("LIMIT " + Math.max(1, Math.min(limit, 200))));
        return list.stream().map(ModelAssetScanTaskConverter::toDomain).toList();
    }

    @Override
    public List<ModelAssetScanTask> findByStatus(AssetScanStatus status) {
        return mapper.selectList(new LambdaQueryWrapper<ModelAssetScanTaskPO>()
                        .eq(ModelAssetScanTaskPO::getStatus, status.wire()))
                .stream().map(ModelAssetScanTaskConverter::toDomain).toList();
    }

    @Override
    public ModelAssetScanTask save(ModelAssetScanTask task) {
        ModelAssetScanTaskPO po = ModelAssetScanTaskConverter.toPO(task);
        mapper.insert(po);
        return ModelAssetScanTaskConverter.toDomain(po);
    }

    @Override
    public void update(ModelAssetScanTask task) {
        mapper.updateById(ModelAssetScanTaskConverter.toPO(task));
    }

    @Override
    public int casUpdate(Long id, String expectedWire, int expectedVersion, java.util.Map<String, Object> sets) {
        UpdateWrapper<ModelAssetScanTaskPO> w = new UpdateWrapper<>();
        w.eq("id", id).eq("status", expectedWire).eq("version", expectedVersion);
        sets.forEach(w::set);
        w.set("version", expectedVersion + 1);
        return mapper.update(null, w);
    }

    @Override
    public List<ModelAssetScanTask> listRunningStartedBefore(OffsetDateTime cutoff, int limit) {
        return mapper.selectList(new LambdaQueryWrapper<ModelAssetScanTaskPO>()
                        .eq(ModelAssetScanTaskPO::getStatus, AssetScanStatus.RUNNING.wire())
                        .lt(ModelAssetScanTaskPO::getStartedAt, cutoff)
                        .orderByAsc(ModelAssetScanTaskPO::getStartedAt)
                        .last("limit " + Math.max(1, limit)))
                .stream().map(ModelAssetScanTaskConverter::toDomain).toList();
    }

    @Override
    public List<ModelAssetScanTask> listFailedFinishedBefore(OffsetDateTime cutoff, int limit) {
        return mapper.selectList(new LambdaQueryWrapper<ModelAssetScanTaskPO>()
                        .eq(ModelAssetScanTaskPO::getStatus, AssetScanStatus.FAILED.wire())
                        .lt(ModelAssetScanTaskPO::getFinishedAt, cutoff)
                        .orderByAsc(ModelAssetScanTaskPO::getFinishedAt)
                        .last("limit " + Math.max(1, limit)))
                .stream().map(ModelAssetScanTaskConverter::toDomain).toList();
    }

    @Override
    public int logicDeleteByIds(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return 0;
        }
        return mapper.deleteBatchIds(ids);
    }

    @Override
    public List<ModelAssetScanTask> listTerminalBefore(OffsetDateTime cutoff, int limit) {
        return mapper.selectList(new LambdaQueryWrapper<ModelAssetScanTaskPO>()
                        .in(ModelAssetScanTaskPO::getStatus, TERMINAL)
                        .lt(ModelAssetScanTaskPO::getCreatedAt, cutoff)
                        .orderByAsc(ModelAssetScanTaskPO::getCreatedAt)
                        .last("limit " + Math.max(1, limit)))
                .stream().map(ModelAssetScanTaskConverter::toDomain).toList();
    }
}
