/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.app.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.maas.chat.adapter.web.dto.ChatPreferenceRequest;
import com.maas.chat.adapter.web.dto.ChatPreferenceView;
import com.maas.chat.infrastructure.persistence.mapper.UserPreferenceMapper;
import com.maas.chat.infrastructure.persistence.po.UserPreferencePO;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Set;

/** 元境账号级语音偏好。 */
@Service
public class ChatPreferenceService {

    private static final Set<String> VOICES = Set.of("zf_001", "zm_010",
            "en_US-lessac-medium", "en_US-amy-medium", "en_GB-alba-medium",
            "en_US-ryan-medium", "fr_FR-siwis-medium", "ru_RU-irina-medium",
            "pt_BR-faber-medium", "ar_JO-kareem-medium", "de_DE-thorsten-medium",
            "es_ES-sharvard-medium", "ja_JP-hi_fi_captain-medium", "ko_KR-kss-medium");

    private static final String DEFAULT_USER_PERSONA =
            "中国男性，沉稳、有文化、友好；英语读写流利，听说能跟上正常语速。";
    private final UserPreferenceMapper mapper;

    public ChatPreferenceService(UserPreferenceMapper mapper) {
        this.mapper = mapper;
    }

    /** 查询当前用户偏好；无记录返回默认值。 */
    public ChatPreferenceView get(long tenantId, long userId) {
        UserPreferencePO po = find(tenantId, userId);
        return po == null ? defaults() : view(po);
    }

    /** 更新当前用户偏好。 */
    @Transactional
    public ChatPreferenceView update(long tenantId, long userId, ChatPreferenceRequest request) {
        UserPreferencePO po = find(tenantId, userId);
        boolean create = po == null;
        if (create) {
            po = new UserPreferencePO();
            po.setTenantId(tenantId);
            po.setUserId(userId);
            po.setVersion(0);
        }
        po.setAutoPlayVoiceSelf(value(request.autoPlayVoiceSelf(), false));
        po.setAutoPlayVoicePeer(value(request.autoPlayVoicePeer(), true));
        po.setAutoReadTextSelf(value(request.autoReadTextSelf(), false));
        po.setAutoReadTextPeer(value(request.autoReadTextPeer(), false));
        po.setAllowDownload(value(request.allowDownload(), false));
        String voice = request.ttsVoiceId() == null || request.ttsVoiceId().isBlank()
                ? "zf_001" : request.ttsVoiceId().trim();
        if (!VOICES.contains(voice)) {
            throw new BizException(ErrorCode.INVALID_PARAM, "不支持朗读音色");
        }
        po.setTtsVoiceId(voice);
        po.setTtsSpeed(request.ttsSpeed() == null ? BigDecimal.ONE : request.ttsSpeed());
        po.setTtsLanguage(request.ttsLanguage() == null || request.ttsLanguage().isBlank()
                ? "zh-CN" : request.ttsLanguage().trim());
        po.setTranslateTarget(request.translateTarget());
        po.setDelegationStyle(request.delegationStyle() == null
                || request.delegationStyle().isBlank() ? "CONCISE" : request.delegationStyle().trim());
        po.setDelegationPersona(request.delegationPersona());
        po.setDelegationMaxChars(request.delegationMaxChars() == null
                ? 80 : request.delegationMaxChars().intValue());
        po.setNativeLanguage(request.nativeLanguage() == null || request.nativeLanguage().isBlank()
                ? "zh-CN" : request.nativeLanguage().trim());
        po.setSecondaryLanguage(request.secondaryLanguage() == null
                || request.secondaryLanguage().isBlank() ? "en-US" : request.secondaryLanguage().trim());
        po.setUserPersona(request.userPersona());
        po.setAutoTranslate(!Boolean.FALSE.equals(request.autoTranslate()));
        po.setUpdatedAt(OffsetDateTime.now());
        if (create) {
            mapper.insert(po);
        } else {
            mapper.updateById(po);
        }
        return view(po);
    }

    private UserPreferencePO find(long tenantId, long userId) {
        return mapper.selectOne(new QueryWrapper<UserPreferencePO>()
                .eq("tenant_id", tenantId)
                .eq("user_id", userId));
    }

    private ChatPreferenceView defaults() {
        return new ChatPreferenceView(false, true, false, false, false,
                "zf_001", BigDecimal.ONE, "zh-CN", null, "CONCISE", null, 80,
                "zh-CN", "en-US", DEFAULT_USER_PERSONA, true);
    }

    private ChatPreferenceView view(UserPreferencePO po) {
        return new ChatPreferenceView(
                Boolean.TRUE.equals(po.getAutoPlayVoiceSelf()),
                !Boolean.FALSE.equals(po.getAutoPlayVoicePeer()),
                Boolean.TRUE.equals(po.getAutoReadTextSelf()),
                Boolean.TRUE.equals(po.getAutoReadTextPeer()),
                Boolean.TRUE.equals(po.getAllowDownload()),
                po.getTtsVoiceId() == null ? "zf_001" : po.getTtsVoiceId(),
                po.getTtsSpeed() == null ? BigDecimal.ONE : po.getTtsSpeed(),
                po.getTtsLanguage() == null ? "zh-CN" : po.getTtsLanguage(),
                po.getTranslateTarget(),
                po.getDelegationStyle() == null ? "CONCISE" : po.getDelegationStyle(),
                po.getDelegationPersona(),
                po.getDelegationMaxChars() == null ? 80 : po.getDelegationMaxChars(),
                po.getNativeLanguage() == null ? "zh-CN" : po.getNativeLanguage(),
                po.getSecondaryLanguage() == null ? "en-US" : po.getSecondaryLanguage(),
                po.getUserPersona() == null ? DEFAULT_USER_PERSONA : po.getUserPersona(),
                !Boolean.FALSE.equals(po.getAutoTranslate()));
    }

    private boolean value(Boolean value, boolean fallback) {
        return value == null ? fallback : value;
    }
}
