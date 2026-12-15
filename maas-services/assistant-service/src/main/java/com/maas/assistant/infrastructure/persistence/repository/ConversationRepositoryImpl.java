/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.assistant.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.maas.assistant.domain.entity.Conversation;
import com.maas.assistant.domain.repository.ConversationRepository;
import com.maas.assistant.infrastructure.persistence.converter.ConversationConverter;
import com.maas.assistant.infrastructure.persistence.mapper.ConversationMapper;
import com.maas.assistant.infrastructure.persistence.po.ConversationPO;
import com.maas.common.core.result.PageResult;
import com.maas.common.mybatis.SearchText;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

/**
 * 会话仓储实现（MyBatis-Plus）。
 *
 * <p>分层：infrastructure。租户条件由拦截器自动注入；逻辑删除由 @TableLogic 处理。</p>
 */
@Repository
public class ConversationRepositoryImpl implements ConversationRepository {

    private final ConversationMapper mapper;

    public ConversationRepositoryImpl(ConversationMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Optional<Conversation> findById(Long id) {
        return Optional.ofNullable(ConversationConverter.toDomain(mapper.selectById(id)));
    }

    @Override
    public Conversation save(Conversation conversation) {
        ConversationPO po = ConversationConverter.toPo(conversation);
        mapper.insert(po);
        conversation.setId(po.getId());
        return conversation;
    }

    @Override
    public void update(Conversation conversation) {
        mapper.updateById(ConversationConverter.toPo(conversation));
    }

    @Override
    public PageResult<Conversation> page(String keyword, OffsetDateTime from, OffsetDateTime to,
                                         long page, long size) {
        LambdaQueryWrapper<ConversationPO> wrapper = new LambdaQueryWrapper<ConversationPO>()
                .apply(SearchText.contains(keyword) != null, "title ILIKE {0}", SearchText.contains(keyword))
                .ge(from != null, ConversationPO::getUpdatedAt, from)
                .le(to != null, ConversationPO::getUpdatedAt, to)
                .orderByDesc(ConversationPO::getUpdatedAt);
        Page<ConversationPO> result = mapper.selectPage(new Page<>(page, size), wrapper);
        List<Conversation> records = result.getRecords().stream()
                .map(ConversationConverter::toDomain).toList();
        return PageResult.of(page, size, result.getTotal(), records);
    }

    @Override
    public void softDelete(Long id) {
        mapper.deleteById(id);
    }
}
