/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.app.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.maas.chat.adapter.web.dto.RoleView;
import com.maas.chat.app.support.RoleCard;
import com.maas.chat.app.support.RoleCatalog;
import com.maas.chat.infrastructure.persistence.mapper.AgentProfileMapper;
import com.maas.chat.infrastructure.persistence.mapper.ParticipantMapper;
import com.maas.chat.infrastructure.persistence.po.AgentProfilePO;
import com.maas.chat.infrastructure.persistence.po.ParticipantPO;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

/** 参与者与内置角色卡服务。 */
@Service
public class ChatParticipantService {

    private final ParticipantMapper participantMapper;
    private final AgentProfileMapper profileMapper;

    public ChatParticipantService(ParticipantMapper participantMapper,
                                  AgentProfileMapper profileMapper) {
        this.participantMapper = participantMapper;
        this.profileMapper = profileMapper;
    }

    /**
     * 确保当前租户的内置机器人角色存在。
     *
     * @param tenantId 租户 ID
     * @return 角色视图
     */
    @Transactional
    public List<RoleView> ensureRoles(long tenantId) {
        List<RoleView> roles = new ArrayList<>();
        for (RoleCard card : RoleCatalog.all()) {
            ParticipantPO bot = findBot(tenantId, card.code());
            if (bot == null) {
                bot = insertBot(tenantId, card);
            }
            AgentProfilePO profile = findProfile(tenantId, bot.getId());
            if (profile == null) {
                profile = insertProfile(tenantId, bot.getId(), card);
            }
            roles.add(new RoleView(bot.getId(), card.code(), bot.getDisplayName(),
                    bot.getAvatarUrl(), profile.getGreeting()));
        }
        return roles;
    }

    /**
     * 确保当前用户有真人参与者。
     *
     * @param tenantId 租户 ID
     * @param userId   用户 ID
     * @return 真人参与者
     */
    @Transactional
    public ParticipantPO ensureHuman(long tenantId, long userId) {
        return ensureHuman(tenantId, userId, "我");
    }

    /**
     * 确保真人参与者存在，并按需更新显示名。
     *
     * @param tenantId    租户 ID
     * @param userId      用户 ID
     * @param displayName 显示名
     * @return 真人参与者
     */
    @Transactional
    public ParticipantPO ensureHuman(long tenantId, long userId, String displayName) {
        QueryWrapper<ParticipantPO> query = new QueryWrapper<ParticipantPO>()
                .eq("tenant_id", tenantId)
                .eq("kind", "HUMAN")
                .eq("user_id", userId)
                .eq("deleted", 0);
        ParticipantPO human = participantMapper.selectOne(query);
        if (human != null) {
            if (displayName != null && !displayName.isBlank()
                    && !displayName.equals(human.getDisplayName())) {
                human.setDisplayName(displayName);
                participantMapper.updateById(human);
            }
            return human;
        }
        ParticipantPO created = new ParticipantPO();
        created.setTenantId(tenantId);
        created.setKind("HUMAN");
        created.setUserId(userId);
        created.setDisplayName(displayName == null || displayName.isBlank() ? "我" : displayName);
        created.setDeleted(0);
        created.setVersion(0);
        try {
            participantMapper.insert(created);
            return created;
        } catch (DuplicateKeyException ex) {
            return participantMapper.selectOne(query);
        }
    }

    /**
     * 按角色编码查找机器人参与者。
     *
     * @param tenantId 租户 ID
     * @param code     角色编码
     * @return 参与者
     */
    public ParticipantPO requireBot(long tenantId, String code) {
        String roleCode = code == null || code.isBlank() ? RoleCatalog.DEFAULT_CODE : code;
        ParticipantPO bot = findBot(tenantId, roleCode);
        if (bot == null) {
            ensureRoles(tenantId);
            bot = findBot(tenantId, roleCode);
        }
        if (bot == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "角色不存在");
        }
        return bot;
    }

    /**
     * 读取机器人角色卡。
     *
     * @param tenantId      租户 ID
     * @param participantId 参与者 ID
     * @return 角色卡
     */
    public AgentProfilePO requireProfile(long tenantId, long participantId) {
        AgentProfilePO profile = findProfile(tenantId, participantId);
        if (profile == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "角色卡不存在");
        }
        return profile;
    }

    private ParticipantPO findBot(long tenantId, String code) {
        return participantMapper.selectOne(new QueryWrapper<ParticipantPO>()
                .eq("tenant_id", tenantId)
                .eq("kind", "BOT")
                .eq("code", code)
                .eq("deleted", 0));
    }

    private AgentProfilePO findProfile(long tenantId, long participantId) {
        return profileMapper.selectOne(new QueryWrapper<AgentProfilePO>()
                .eq("tenant_id", tenantId)
                .eq("participant_id", participantId));
    }

    private ParticipantPO insertBot(long tenantId, RoleCard card) {
        ParticipantPO bot = new ParticipantPO();
        bot.setTenantId(tenantId);
        bot.setKind("BOT");
        bot.setCode(card.code());
        bot.setDisplayName(card.name());
        bot.setDeleted(0);
        bot.setVersion(0);
        try {
            participantMapper.insert(bot);
            return bot;
        } catch (DuplicateKeyException ex) {
            return findBot(tenantId, card.code());
        }
    }

    private AgentProfilePO insertProfile(long tenantId, long participantId, RoleCard card) {
        AgentProfilePO profile = new AgentProfilePO();
        profile.setTenantId(tenantId);
        profile.setParticipantId(participantId);
        profile.setSystemPrompt(card.systemPrompt());
        profile.setGreeting(card.greeting());
        profile.setVoiceId(card.voiceId());
        profile.setNativeLanguage(card.nativeLanguage());
        profile.setSecondaryLanguage(card.secondaryLanguage());
        profile.setSecondaryVoiceId(card.secondaryVoiceId());
        profile.setRoleSpec(com.maas.chat.app.support.ChatRoleSpecs.roleSpec(card.code()));
        profile.setLanguagePolicy(com.maas.chat.app.support.ChatRoleSpecs.languagePolicy(card.code()));
        profile.setSpeechSpeed(card.speechSpeed());
        profile.setMaxReplyChars(card.maxReplyChars());
        profile.setAllowTables(card.allowTables());
        profile.setVersion(0);
        try {
            profileMapper.insert(profile);
            return profile;
        } catch (DuplicateKeyException ex) {
            return findProfile(tenantId, participantId);
        }
    }
}
