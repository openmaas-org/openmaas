package com.maas.basemodel.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.maas.basemodel.domain.entity.ModelAssetVariant;
import com.maas.basemodel.domain.repository.ModelAssetVariantRepository;
import com.maas.basemodel.infrastructure.persistence.converter.ModelAssetVariantConverter;
import com.maas.basemodel.infrastructure.persistence.mapper.ModelAssetVariantMapper;
import com.maas.basemodel.infrastructure.persistence.po.ModelAssetVariantPO;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/** 基模变体资产仓储实现。 */
@Repository
public class ModelAssetVariantRepositoryImpl implements ModelAssetVariantRepository {

    private final ModelAssetVariantMapper mapper;

    public ModelAssetVariantRepositoryImpl(ModelAssetVariantMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Optional<ModelAssetVariant> findById(Long id) {
        return Optional.ofNullable(ModelAssetVariantConverter.toDomain(mapper.selectById(id)));
    }

    @Override
    public Optional<ModelAssetVariant> findByKey(Long baseModelId, String revision, String variant) {
        List<ModelAssetVariantPO> list = mapper.selectList(new LambdaQueryWrapper<ModelAssetVariantPO>()
                .eq(ModelAssetVariantPO::getBaseModelId, baseModelId)
                .eq(ModelAssetVariantPO::getRevision, revision)
                .eq(ModelAssetVariantPO::getVariant, variant).last("LIMIT 1"));
        return list.isEmpty() ? Optional.empty() : Optional.of(ModelAssetVariantConverter.toDomain(list.get(0)));
    }

    @Override
    public List<ModelAssetVariant> listByModel(Long baseModelId, String revision, int limit) {
        LambdaQueryWrapper<ModelAssetVariantPO> w = new LambdaQueryWrapper<ModelAssetVariantPO>()
                .eq(ModelAssetVariantPO::getBaseModelId, baseModelId)
                .eq(revision != null, ModelAssetVariantPO::getRevision, revision)
                .orderByAsc(ModelAssetVariantPO::getVariant);
        if (limit > 0) {
            w.last("limit " + limit);
        }
        return mapper.selectList(w).stream().map(ModelAssetVariantConverter::toDomain).toList();
    }

    @Override
    public List<ModelAssetVariant> listBySizeNull(int limit) {
        LambdaQueryWrapper<ModelAssetVariantPO> w = new LambdaQueryWrapper<ModelAssetVariantPO>()
                .isNull(ModelAssetVariantPO::getSizeBytes)
                .orderByAsc(ModelAssetVariantPO::getId);
        if (limit > 0) {
            w.last("limit " + limit);
        }
        return mapper.selectList(w).stream().map(ModelAssetVariantConverter::toDomain).toList();
    }

    @Override
    public List<ModelAssetVariant> listByModelIds(List<Long> baseModelIds) {
        if (baseModelIds == null || baseModelIds.isEmpty()) {
            return List.of();
        }
        return mapper.selectList(new LambdaQueryWrapper<ModelAssetVariantPO>()
                        .in(ModelAssetVariantPO::getBaseModelId, baseModelIds))
                .stream().map(ModelAssetVariantConverter::toDomain).toList();
    }

    @Override
    public List<ModelAssetVariant> listSchedulableByModel(Long baseModelId, String revision) {
        return mapper.selectList(new LambdaQueryWrapper<ModelAssetVariantPO>()
                        .eq(ModelAssetVariantPO::getBaseModelId, baseModelId)
                        .eq(revision != null, ModelAssetVariantPO::getRevision, revision)
                        .in(ModelAssetVariantPO::getStatus, "ready", "warn")
                        .orderByAsc(ModelAssetVariantPO::getVariant))
                .stream().map(ModelAssetVariantConverter::toDomain)
                .filter(ModelAssetVariant::schedulable).toList();
    }

    @Override
    public ModelAssetVariant save(ModelAssetVariant variant) {
        ModelAssetVariantPO po = ModelAssetVariantConverter.toPO(variant);
        mapper.insert(po);
        return ModelAssetVariantConverter.toDomain(po);
    }

    @Override
    public void update(ModelAssetVariant variant) {
        ModelAssetVariantPO po = ModelAssetVariantConverter.toPO(variant);
        UpdateWrapper<ModelAssetVariantPO> w = new UpdateWrapper<>();
        w.eq("id", po.getId());
        w.set("storage_prefix", po.getStoragePrefix());
        w.set("entry_path", po.getEntryPath());
        w.set("entry_digest", po.getEntryDigest());
        w.set("status", po.getStatus());
        w.set("disposition", po.getDisposition());
        w.set("role", po.getRole());
        w.set("retry_count", po.getRetryCount());
        w.set("architecture_json", po.getArchitectureJson());
        w.set("quantization_json", po.getQuantizationJson());
        w.set("license_json", po.getLicenseJson());
        w.set("provenance_json", po.getProvenanceJson());
        w.set("compatibility_json", po.getCompatibilityJson());
        w.set("security_json", po.getSecurityJson());
        w.set("report_uri", po.getReportUri());
        w.set("size_bytes", po.getSizeBytes());
        w.set("reason_json", po.getReasonJson());
        w.set("error_message", po.getErrorMessage());
        w.set("acked_at", po.getAckedAt());
        w.set("acked_by", po.getAckedBy());
        w.set("ack_note", po.getAckNote());
        w.set("started_at", po.getStartedAt());
        w.set("finished_at", po.getFinishedAt());
        mapper.update(null, w);
    }

    @Override
    public int deleteMissing(Long baseModelId, String revision, java.util.Collection<String> keepVariants) {
        UpdateWrapper<ModelAssetVariantPO> w = new UpdateWrapper<>();
        w.eq("base_model_id", baseModelId);
        if (revision != null) {
            w.eq("revision", revision);
        }
        if (keepVariants != null && !keepVariants.isEmpty()) {
            w.notIn("variant", keepVariants);
        }
        return mapper.delete(w);
    }

    @Override
    public int casUpdate(Long id, String expectedWire, int expectedVersion, java.util.Map<String, Object> sets) {
        UpdateWrapper<ModelAssetVariantPO> w = new UpdateWrapper<>();
        w.eq("id", id).eq("status", expectedWire).eq("version", expectedVersion);
        sets.forEach(w::set);
        w.set("version", expectedVersion + 1);
        return mapper.update(null, w);
    }
}
