/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.assistant.app.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.assistant.domain.entity.KbEntry;
import com.maas.assistant.domain.repository.KbRepository;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 知识库服务：检索与维护。
 *
 * <p>分层：app。检索语言缺失回退 zh-CN。</p>
 */
@Service
public class KbService {

    private final KbRepository repository;
    private final ObjectMapper objectMapper;

    public KbService(KbRepository repository, ObjectMapper objectMapper) {
        this.repository = repository;
        this.objectMapper = objectMapper;
    }

    /** Top-N 检索。 */
    public List<KbRepository.Hit> search(String locale, String module, String query, int limit) {
        return repository.search(locale, module, query, limit);
    }

    /** 分页列出条目（含指定语言标题/正文）。 */
    public List<KbRepository.EntryView> list(String locale, String module, long page, long size) {
        return repository.list(locale, module, page, size);
    }

    /** 条目详情。 */
    public KbRepository.EntryView detail(long id, String locale) {
        return repository.findView(id, locale)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "知识条目不存在"));
    }

    /**
     * 新建条目 + 指定语言正文。
     *
     * @param cmd 新建命令
     * @return 条目视图
     */
    @Transactional
    public KbRepository.EntryView create(CreateCmd cmd) {
        KbEntry entry = new KbEntry();
        entry.setModule(cmd.module());
        entry.setSubModule(cmd.subModule());
        entry.setSlug(cmd.slug());
        entry.setTagsJson(toJson(cmd.tags()));
        entry.setRelatedIdsJson(toJson(cmd.relatedIds()));
        entry.setStatus("active");
        entry.setSortNo(cmd.sortNo() == null ? 0 : cmd.sortNo());
        repository.save(entry);
        String locale = cmd.locale() == null || cmd.locale().isBlank() ? "zh-CN" : cmd.locale();
        repository.upsertI18n(entry.getId(), locale, cmd.title(), cmd.content());
        return detail(entry.getId(), locale);
    }

    /**
     * 更新条目（基础信息 + 可选正文）。
     *
     * @param id   条目 ID
     * @param cmd  更新命令
     * @param locale 正文语言（可空=不改正文）
     * @return 条目视图
     */
    @Transactional
    public KbRepository.EntryView update(long id, UpdateCmd cmd, String locale) {
        KbEntry entry = repository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "知识条目不存在"));
        if (cmd.tags() != null) {
            entry.setTagsJson(toJson(cmd.tags()));
        }
        if (cmd.relatedIds() != null) {
            entry.setRelatedIdsJson(toJson(cmd.relatedIds()));
        }
        if (cmd.status() != null) {
            entry.setStatus(cmd.status());
        }
        if (cmd.sortNo() != null) {
            entry.setSortNo(cmd.sortNo());
        }
        repository.update(entry);
        if (cmd.title() != null && cmd.content() != null) {
            String loc = locale == null || locale.isBlank() ? "zh-CN" : locale;
            repository.upsertI18n(id, loc, cmd.title(), cmd.content());
        }
        return detail(id, locale);
    }

    /** 归档条目。 */
    @Transactional
    public void archive(long id) {
        KbEntry entry = repository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "知识条目不存在"));
        entry.setStatus("archived");
        repository.update(entry);
    }

    private String toJson(List<?> values) {
        try {
            return objectMapper.writeValueAsString(values == null ? List.of() : values);
        } catch (Exception ex) {
            return "[]";
        }
    }

    /** 新建命令。 */
    public record CreateCmd(String module, String subModule, String slug, List<String> tags,
                            List<Long> relatedIds, Integer sortNo, String locale, String title,
                            String content) {
    }

    /** 更新命令。 */
    public record UpdateCmd(List<String> tags, List<Long> relatedIds, String status, Integer sortNo,
                            String title, String content) {
    }
}
