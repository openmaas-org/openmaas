/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.result.PageResult;
import com.maas.image.app.dto.SpecConvertResult;
import com.maas.image.app.dto.SpecFormatResult;
import com.maas.image.app.dto.SpecValidationResult;
import com.maas.image.app.support.ImageSpecValidator;
import com.maas.image.app.support.SpecDiff;
import com.maas.image.app.support.SpecHasher;
import com.maas.image.app.support.SpecTextCodec;
import com.maas.image.app.dto.SpecListItem;
import com.maas.image.app.dto.SpecDetailView;
import com.maas.image.app.dto.SpecStatsView;
import com.maas.image.domain.entity.ImageSpec;
import com.maas.image.domain.entity.ImageSpecHistory;
import com.maas.image.domain.repository.ImageSpecHistoryRepository;
import com.maas.image.domain.repository.ImageSpecRepository;
import com.maas.image.domain.repository.BuildTaskRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

/** 镜像规约服务：CRUD + 双层校验（格式+语义）。分层：app/service。 */
@Service
public class ImageSpecService {

    private final ImageSpecRepository repository;
    private final ImageSpecHistoryRepository historyRepository;
    private final ImageSpecValidator validator;
    private final SpecTextCodec codec;
    private final ObjectMapper objectMapper;
    private final SpecHasher specHasher;
    private final BuildTaskRepository buildTaskRepository;

    public ImageSpecService(ImageSpecRepository repository, ImageSpecHistoryRepository historyRepository,
                            ImageSpecValidator validator, SpecTextCodec codec, ObjectMapper objectMapper,
                            SpecHasher specHasher, BuildTaskRepository buildTaskRepository) {
        this.repository = repository;
        this.historyRepository = historyRepository;
        this.validator = validator;
        this.codec = codec;
        this.objectMapper = objectMapper;
        this.specHasher = specHasher;
        this.buildTaskRepository = buildTaskRepository;
    }

    /**
     * 校验（不保存）。
     *
     * @param specJson 规约 JSON
     * @return 校验结果
     */
    public SpecValidationResult validate(String text) {
        String json;
        try {
            json = codec.toJson(text);
        } catch (IllegalArgumentException ex) {
            return new SpecValidationResult(false, java.util.List.of(ex.getMessage()), java.util.List.of());
        }
        var r = validator.validate(json);
        return new SpecValidationResult(r.errors().isEmpty(), r.errors(), r.warnings());
    }

    /**
     * 文本转换（JSON↔YAML）并校验。
     *
     * @param text   原始文本（JSON 或 YAML）
     * @param format 目标格式提示（json|yaml，仅用于返回，两格式均返回）
     * @return 转换结果
     */
    public SpecConvertResult convert(String text, String format) {
        String json;
        try {
            json = codec.toJson(text);
        } catch (IllegalArgumentException ex) {
            return new SpecConvertResult(false, null, null,
                    java.util.List.of(ex.getMessage()), java.util.List.of());
        }
        var r = validator.validate(json);
        String yaml = null;
        try {
            yaml = codec.toYaml(json);
        } catch (Exception ignored) {  // noqa: BLE001
            // YAML 渲染失败不阻断 JSON
        }
        return new SpecConvertResult(r.errors().isEmpty(), json, yaml, r.errors(), r.warnings());
    }

    /**
     * 格式化规约文本（统一缩进/结构）。
     *
     * @param text   原始文本
     * @param format 目标格式 json|yaml
     * @return 格式化结果
     */
    public SpecFormatResult format(String text, String format) {
        String json;
        try {
            json = codec.toJson(text);
        } catch (IllegalArgumentException ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, ex.getMessage());
        }
        if ("yaml".equalsIgnoreCase(format)) {
            return new SpecFormatResult(codec.toYaml(json), "yaml");
        }
        return new SpecFormatResult(json, "json");
    }

    /**
     * 创建规约。
     *
     * @param specJson 规约 JSON
     * @return 新建规约
     */
    @Transactional
    public ImageSpec create(String rawText) {
        String specJson = normalize(rawText);
        var v = validate(specJson);
        if (!v.valid()) {
            throw new BizException(ErrorCode.INVALID_PARAM, String.join("; ", v.errors()));
        }
        JsonNode root = parse(specJson);
        String name = root.path("metadata").path("name").asText();
        if (repository.findByName(name).isPresent()) {
            throw new BizException(ErrorCode.DATA_CONFLICT, "规约名称已存在: " + name);
        }
        ImageSpec spec = new ImageSpec();
        spec.setName(name);
        spec.setDescription(root.path("metadata").path("description").asText(null));
        spec.setLabelsJson(root.path("metadata").path("labels").isObject()
                ? root.path("metadata").path("labels").toString() : null);
        spec.setSpecJson(specJson);
        ImageSpec saved = repository.save(spec);
        appendHistory(saved);
        return saved;
    }

    /**
     * 更新规约。
     *
     * @param id       规约 ID
     * @param specJson 规约 JSON
     * @return 更新后规约
     */
    @Transactional
    public ImageSpec update(Long id, String rawText) {
        String specJson = normalize(rawText);
        ImageSpec spec = require(id);
        var v = validate(specJson);
        if (!v.valid()) {
            throw new BizException(ErrorCode.INVALID_PARAM, String.join("; ", v.errors()));
        }
        JsonNode root = parse(specJson);
        String name = root.path("metadata").path("name").asText();
        repository.findByName(name).ifPresent(other -> {
            if (!other.getId().equals(id)) {
                throw new BizException(ErrorCode.DATA_CONFLICT, "规约名称已存在: " + name);
            }
        });
        spec.setName(name);
        spec.setDescription(root.path("metadata").path("description").asText(null));
        spec.setLabelsJson(root.path("metadata").path("labels").isObject()
                ? root.path("metadata").path("labels").toString() : null);
        spec.setSpecJson(specJson);
        repository.update(spec);
        appendHistory(spec);
        return spec;
    }

    /** 详情。 */
    public ImageSpec get(Long id) {
        return require(id);
    }

    /** 分页（列表视图）。 */
    public PageResult<SpecListItem> pageView(String keyword, String sort, long page, long size) {
        PageResult<ImageSpec> r = repository.page(keyword, sort, page, size);
        return PageResult.of(r.page(), r.size(), r.total(),
                r.records().stream().map(this::toListItem).toList());
    }

    /** 详情视图。 */
    public SpecDetailView detailView(Long id) {
        return toDetailView(require(id));
    }

    /** 关联统计（批量，异步填充列表）。 */
    public java.util.List<SpecStatsView> stats(java.util.List<Long> specIds) {
        if (specIds == null || specIds.isEmpty()) {
            return java.util.List.of();
        }
        var historyCounts = historyRepository.countsBySpecIds(specIds);
        var buildCounts = buildTaskRepository.countsBySpecIds(specIds);
        var latest = buildTaskRepository.latestBySpecIds(specIds);
        java.util.List<SpecStatsView> out = new ArrayList<>();
        for (Long id : specIds) {
            var b = latest.get(id);
            out.add(new SpecStatsView(id,
                    historyCounts.getOrDefault(id, 0L),
                    buildCounts.getOrDefault(id, 0L),
                    b == null || b.getStatus() == null ? null : b.getStatus().wire(),
                    b == null ? null : (b.getFinishedAt() != null ? b.getFinishedAt() : b.getCreatedAt()),
                    b == null ? null : b.getId()));
        }
        return out;
    }

    /** 按规约分页查询关联构建。 */
    public PageResult<com.maas.image.domain.entity.BuildTask> builds(Long specId, long page, long size) {
        require(specId);
        return buildTaskRepository.pageBySpecId(specId, page, size);
    }

    /** 规约主体字段（baseImage/platforms/vendor/accelerator）解析。 */
    private record SpecBits(String baseImage, java.util.List<String> platforms, String vendor, String accelerator) {
    }

    private SpecBits bits(String specJson) {
        try {
            JsonNode root = objectMapper.readTree(specJson);
            JsonNode spec = root.has("spec") ? root.path("spec") : root;
            java.util.List<String> platforms = new ArrayList<>();
            spec.path("platforms").forEach(n -> platforms.add(n.asText()));
            return new SpecBits(spec.path("baseImage").asText(null), platforms,
                    spec.path("vendor").asText(null), spec.path("accelerator").asText(null));
        } catch (Exception ex) {  // noqa: BLE001
            return new SpecBits(null, java.util.List.of(), null, null);
        }
    }

    private SpecListItem toListItem(ImageSpec s) {
        SpecBits b = bits(s.getSpecJson());
        return new SpecListItem(s.getId(), s.getName(), s.getDescription(), s.getLabelsJson(),
                b.baseImage(), b.platforms(), b.vendor(), b.accelerator(),
                specHasher.hash(s.getSpecJson()), s.getCreatedAt(), s.getUpdatedAt());
    }

    private SpecDetailView toDetailView(ImageSpec s) {
        SpecBits b = bits(s.getSpecJson());
        return new SpecDetailView(s.getId(), s.getName(), s.getDescription(), s.getLabelsJson(), s.getSpecJson(),
                b.baseImage(), b.platforms(), b.vendor(), b.accelerator(),
                specHasher.hash(s.getSpecJson()), s.getCreatedBy(), s.getUpdatedBy(),
                s.getCreatedAt(), s.getUpdatedAt());
    }

    /** 删除。 */
    @Transactional
    public void delete(Long id) {
        require(id);
        repository.delete(id);
    }

    /** 历史版本（新→旧）。 */
    public List<ImageSpecHistory> history(Long id) {
        require(id);
        return historyRepository.listBySpec(id);
    }

    /** 回滚到指定历史版本（生成新版本）。 */
    @Transactional
    public ImageSpec rollback(Long id, Long historyId) {
        ImageSpec spec = require(id);
        ImageSpecHistory h = historyRepository.findById(historyId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "历史版本不存在: " + historyId));
        if (!h.getSpecId().equals(id)) {
            throw new BizException(ErrorCode.INVALID_PARAM, "历史版本不属于该规约");
        }
        spec.setSpecJson(h.getSpecJson());
        spec.setDescription(h.getDescription());
        spec.setLabelsJson(h.getLabelsJson());
        repository.update(spec);
        appendHistory(spec);
        return spec;
    }

    /** 文本差异（新旧）。 */
    public List<SpecDiff.Entry> diff(String left, String right) {
        try {
            return SpecDiff.diff(objectMapper.readTree(codec.toJson(left)),
                    objectMapper.readTree(codec.toJson(right)));
        } catch (IllegalArgumentException ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, ex.getMessage());
        } catch (Exception ex) {  // noqa: BLE001
            throw new BizException(ErrorCode.INVALID_PARAM, "差异计算失败: " + ex.getMessage());
        }
    }

    /** 导出全部规约为 JSON 数组或 YAML。 */
    public String export(String format) {
        List<Object> list = new ArrayList<>();
        for (ImageSpec s : repository.listAll()) {
            try {
                list.add(objectMapper.readValue(s.getSpecJson(), Object.class));
            } catch (Exception ex) {  // noqa: BLE001
                // 跳过无法解析的
            }
        }
        try {
            String json = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(list);
            return "yaml".equalsIgnoreCase(format) ? codec.toYaml(json) : json;
        } catch (Exception ex) {  // noqa: BLE001
            throw new BizException(ErrorCode.INVALID_PARAM, "导出失败: " + ex.getMessage());
        }
    }

    /**
     * 批量导入。
     *
     * @param text   文本（JSON 数组 / YAML 列表 / {items:[]}）
     * @param dryRun 仅校验
     * @return 结果
     */
    @Transactional
    public ImportResult importSpecs(String text, boolean dryRun) {
        List<Object> objs;
        try {
            objs = codec.parseList(text);
        } catch (IllegalArgumentException ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, ex.getMessage());
        }
        List<ImportItem> items = new ArrayList<>();
        for (Object obj : objs) {
            String json;
            try {
                json = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(obj);
            } catch (Exception ex) {  // noqa: BLE001
                items.add(new ImportItem(null, "invalid", List.of("序列化失败")));
                continue;
            }
            List<String> errors = validator.validate(json).errors();
            String name = "";
            try {
                name = objectMapper.readTree(json).path("metadata").path("name").asText("");
            } catch (Exception ignored) {  // noqa: BLE001
                // ignore
            }
            if (!errors.isEmpty()) {
                items.add(new ImportItem(name, "invalid", errors));
                continue;
            }
            if (name.isBlank() || repository.findByName(name).isPresent()) {
                items.add(new ImportItem(name, "skipped", List.of("同名规约已存在")));
                continue;
            }
            if (dryRun) {
                items.add(new ImportItem(name, "valid", List.of()));
                continue;
            }
            create(json);
            items.add(new ImportItem(name, "created", List.of()));
        }
        return new ImportResult(items.size(), items);
    }

    /**
     * 批量迁移（规范化 + 校验）。
     *
     * @param dryRun 仅检查
     * @return 报告
     */
    @Transactional
    public MigrateResult migrate(boolean dryRun) {
        List<MigrateItem> items = new ArrayList<>();
        for (ImageSpec s : repository.listAll()) {
            String normalized;
            try {
                normalized = codec.toJson(s.getSpecJson());
            } catch (IllegalArgumentException ex) {
                items.add(new MigrateItem(s.getId(), s.getName(), "invalid", List.of(ex.getMessage())));
                continue;
            }
            List<String> errors = validator.validate(normalized).errors();
            if (!errors.isEmpty()) {
                items.add(new MigrateItem(s.getId(), s.getName(), "invalid", errors));
                continue;
            }
            boolean changed = !normalized.equals(s.getSpecJson());
            if (changed && !dryRun) {
                s.setSpecJson(normalized);
                repository.update(s);
                appendHistory(s);
            }
            String status = changed ? (dryRun ? "would_migrate" : "migrated") : "unchanged";
            items.add(new MigrateItem(s.getId(), s.getName(), status, List.of()));
        }
        long migrated = items.stream().filter(i -> "migrated".equals(i.status())).count();
        long invalid = items.stream().filter(i -> "invalid".equals(i.status())).count();
        return new MigrateResult(items.size(), migrated, invalid, items);
    }

    private void appendHistory(ImageSpec spec) {
        ImageSpecHistory h = new ImageSpecHistory();
        h.setSpecId(spec.getId());
        h.setName(spec.getName());
        h.setDescription(spec.getDescription());
        h.setLabelsJson(spec.getLabelsJson());
        h.setSpecJson(spec.getSpecJson());
        historyRepository.append(h);
    }

    private ImageSpec require(Long id) {
        return repository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "规约不存在: " + id));
    }

    /** 任意文本 → 规范 JSON（解析失败抛 400）。 */
    private String normalize(String text) {
        try {
            return codec.toJson(text);
        } catch (IllegalArgumentException ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, ex.getMessage());
        }
    }

    private JsonNode parse(String specJson) {
        try {
            return objectMapper.readTree(specJson);
        } catch (Exception ex) {  // noqa: BLE001
            throw new BizException(ErrorCode.INVALID_PARAM, "规约 JSON 解析失败: " + ex.getMessage());
        }
    }

    /**
     * 导入项结果。
     *
     * @param name   名称
     * @param status valid|created|skipped|invalid
     * @param errors 错误
     */
    public record ImportItem(String name, String status, List<String> errors) {
    }

    /**
     * 导入结果。
     *
     * @param total 总数
     * @param items 明细
     */
    public record ImportResult(int total, List<ImportItem> items) {
    }

    /**
     * 迁移明细。
     *
     * @param id     规约 ID
     * @param name   名称
     * @param status migrated|unchanged|invalid
     * @param errors 错误
     */
    public record MigrateItem(Long id, String name, String status, List<String> errors) {
    }

    /**
     * 迁移结果。
     *
     * @param total    总数
     * @param migrated 已迁移
     * @param invalid  非法
     * @param items    明细
     */
    public record MigrateResult(int total, long migrated, long invalid, List<MigrateItem> items) {
    }
}
