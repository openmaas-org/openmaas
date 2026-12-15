/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.assistant.infrastructure.persistence.repository;

import com.maas.assistant.domain.entity.KbEntry;
import com.maas.assistant.domain.repository.KbRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * 知识库仓储实现（JdbcTemplate）。
 *
 * <p>分层：infrastructure。语言缺失回退 zh-CN。</p>
 */
@Repository
public class KbRepositoryImpl implements KbRepository {

    private final JdbcTemplate jdbc;

    public KbRepositoryImpl(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<Hit> search(String locale, String module, String query, int limit) {
        StringBuilder sql = new StringBuilder(
                "SELECT e.id, e.module, e.sub_module, e.slug,"
                        + " coalesce(i.title, f.title) AS title, coalesce(i.content, f.content) AS content"
                        + " FROM kb_entry e"
                        + " LEFT JOIN kb_entry_i18n i ON i.entry_id=e.id AND i.locale=?"
                        + " LEFT JOIN kb_entry_i18n f ON f.entry_id=e.id AND f.locale='zh-CN'"
                        + " WHERE e.status='active'");
        List<Object> params = new ArrayList<>(List.of(locale == null ? "zh-CN" : locale));
        if (module != null && !module.isBlank()) {
            sql.append(" AND e.module=?");
            params.add(module);
        }
        if (query != null && !query.isBlank()) {
            sql.append(" AND (coalesce(i.title,f.title) ILIKE ? OR coalesce(i.content,f.content) ILIKE ?"
                    + " OR e.tags::text ILIKE ?)");
            String like = "%" + query + "%";
            params.add(like);
            params.add(like);
            params.add(like);
        }
        if (module != null && !module.isBlank()) {
            sql.append(" ORDER BY e.sort_no, e.id");
        } else {
            sql.append(" ORDER BY e.module, e.sort_no, e.id");
        }
        sql.append(" LIMIT ?");
        params.add(Math.max(1, Math.min(limit, 20)));
        return jdbc.query(sql.toString(), (rs, i) -> new Hit(rs.getLong("id"), rs.getString("module"),
                rs.getString("sub_module"), rs.getString("slug"), rs.getString("title"),
                rs.getString("content")), params.toArray());
    }

    @Override
    public Optional<KbEntry> findById(long id) {
        List<KbEntry> list = jdbc.query("SELECT id, module, sub_module, slug, tags::text AS tags,"
                        + " related_ids::text AS related, status, sort_no, created_at, updated_at"
                        + " FROM kb_entry WHERE id=?",
                (rs, i) -> mapEntry(rs), id);
        return list.isEmpty() ? Optional.empty() : Optional.of(list.get(0));
    }

    @Override
    public Optional<EntryView> findView(long id, String locale) {
        List<EntryView> list = listSql(" WHERE e.id=? LIMIT 1", locale, List.of(id));
        return list.isEmpty() ? Optional.empty() : Optional.of(list.get(0));
    }

    @Override
    public List<EntryView> list(String locale, String module, long page, long size) {
        List<Object> params = new ArrayList<>();
        String where = "";
        if (module != null && !module.isBlank()) {
            where = " WHERE e.module=?";
            params.add(module);
        }
        params.add(Math.max(0, (page - 1) * size));
        params.add(Math.max(1, Math.min(size, 200)));
        return listSql(where + " ORDER BY e.module, e.sort_no, e.id OFFSET ? LIMIT ?", locale, params);
    }

    private List<EntryView> listSql(String suffix, String locale, List<Object> params) {
        String sql = "SELECT e.id, e.module, e.sub_module, e.slug, e.tags::text AS tags,"
                + " e.related_ids::text AS related, e.status, e.sort_no, e.created_at, e.updated_at,"
                + " coalesce(i.title,f.title) AS title, coalesce(i.content,f.content) AS content"
                + " FROM kb_entry e"
                + " LEFT JOIN kb_entry_i18n i ON i.entry_id=e.id AND i.locale=?"
                + " LEFT JOIN kb_entry_i18n f ON f.entry_id=e.id AND f.locale='zh-CN'"
                + suffix;
        List<Object> ordered = new ArrayList<>();
        ordered.add(locale == null ? "zh-CN" : locale);
        ordered.addAll(params);
        return jdbc.query(sql, (rs, i) -> new EntryView(mapEntry(rs), locale,
                rs.getString("title"), rs.getString("content")), ordered.toArray());
    }

    private KbEntry mapEntry(java.sql.ResultSet rs) throws java.sql.SQLException {
        KbEntry entry = new KbEntry();
        entry.setId(rs.getLong("id"));
        entry.setModule(rs.getString("module"));
        entry.setSubModule(rs.getString("sub_module"));
        entry.setSlug(rs.getString("slug"));
        entry.setTagsJson(rs.getString("tags"));
        entry.setRelatedIdsJson(rs.getString("related"));
        entry.setStatus(rs.getString("status"));
        entry.setSortNo(rs.getInt("sort_no"));
        entry.setCreatedAt(rs.getObject("created_at", OffsetDateTime.class));
        entry.setUpdatedAt(rs.getObject("updated_at", OffsetDateTime.class));
        return entry;
    }

    @Override
    public KbEntry save(KbEntry entry) {
        jdbc.update("INSERT INTO kb_entry (id, module, sub_module, slug, tags, related_ids, status,"
                        + " sort_no, created_at, updated_at, version)"
                        + " VALUES ((extract(epoch from now())*1000000)::bigint, ?, ?, ?, ?::jsonb, ?::jsonb,"
                        + " ?, ?, now(), now(), 0)",
                entry.getModule(), entry.getSubModule(), entry.getSlug(), entry.getTagsJson(),
                entry.getRelatedIdsJson(), entry.getStatus(), entry.getSortNo() == null ? 0 : entry.getSortNo());
        Long id = jdbc.queryForObject("SELECT id FROM kb_entry WHERE module=? AND sub_module=? AND slug=?",
                Long.class, entry.getModule(), entry.getSubModule(), entry.getSlug());
        entry.setId(id);
        return entry;
    }

    @Override
    public void update(KbEntry entry) {
        jdbc.update("UPDATE kb_entry SET tags=?::jsonb, related_ids=?::jsonb, status=?, sort_no=?,"
                        + " updated_at=now() WHERE id=?",
                entry.getTagsJson(), entry.getRelatedIdsJson(), entry.getStatus(),
                entry.getSortNo() == null ? 0 : entry.getSortNo(), entry.getId());
    }

    @Override
    public void upsertI18n(long entryId, String locale, String title, String content) {
        int updated = jdbc.update("UPDATE kb_entry_i18n SET title=?, content=?, updated_at=now()"
                + " WHERE entry_id=? AND locale=?", title, content, entryId, locale);
        if (updated == 0) {
            jdbc.update("INSERT INTO kb_entry_i18n (id, entry_id, locale, title, content, updated_at)"
                            + " VALUES ((extract(epoch from now())*1000000)::bigint, ?, ?, ?, ?, now())",
                    entryId, locale, title, content);
        }
    }
}
