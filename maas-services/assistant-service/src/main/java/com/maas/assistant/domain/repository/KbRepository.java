/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.assistant.domain.repository;

import com.maas.assistant.domain.entity.KbEntry;

import java.util.List;
import java.util.Optional;

/**
 * 知识库仓储端口。
 *
 * <p>分层：domain 定义接口，infrastructure 实现。</p>
 */
public interface KbRepository {

    /** 检索命中（本地化后的标题/正文）。 */
    record Hit(long id, String module, String subModule, String slug, String title, String content) {
    }

    /** 条目视图（含指定语言标题）。 */
    record EntryView(KbEntry entry, String locale, String title, String content) {
    }

    /**
     * Top-N 检索：按模块过滤 + 关键词（标题/正文/标签）匹配，语言缺省回退 zh-CN。
     *
     * @param locale 语言
     * @param module 模块，可空
     * @param query  关键词，可空
     * @param limit  条数
     * @return 命中列表
     */
    List<Hit> search(String locale, String module, String query, int limit);

    /** 按 ID 查询条目。 */
    Optional<KbEntry> findById(long id);

    /** 条目 + 指定语言正文。 */
    Optional<EntryView> findView(long id, String locale);

    /** 分页/列出条目（指定语言标题）。 */
    List<EntryView> list(String locale, String module, long page, long size);

    /** 新增或更新条目。 */
    KbEntry save(KbEntry entry);

    /** 更新条目基础信息。 */
    void update(KbEntry entry);

    /** upsert 某语言正文。 */
    void upsertI18n(long entryId, String locale, String title, String content);
}
