/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.app.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.maas.chat.app.port.ChatLlmException;
import com.maas.chat.app.port.ChatLlmOptions;
import com.maas.chat.app.support.ChatSecretCipher;
import com.maas.chat.infrastructure.persistence.mapper.LlmPolicyMapper;
import com.maas.chat.infrastructure.persistence.mapper.ModelProfileMapper;
import com.maas.chat.infrastructure.persistence.po.AgentProfilePO;
import com.maas.chat.infrastructure.persistence.po.LlmPolicyPO;
import com.maas.chat.infrastructure.persistence.po.ModelProfilePO;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import org.springframework.beans.factory.annotation.Value;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;

/** LLM 配置解析：角色 external → 租户默认 external → 平台默认。 */
@Service
public class ChatModelProfileService {

    private static final Logger log = LoggerFactory.getLogger(ChatModelProfileService.class);

    private final ModelProfileMapper profileMapper;
    private final LlmPolicyMapper policyMapper;
    private final ChatSecretCipher cipher;

    private final String platformBaseUrl;
    private final String platformApiKey;
    private final String platformModel;
    private final BigDecimal platformTemperature;
    private final int platformMaxTokens;
    private final String legacyBaseUrl;
    private final String legacyApiKey;
    private final String legacyModel;
    private final Long delegationProfileId;

    public ChatModelProfileService(
            ModelProfileMapper profileMapper,
            LlmPolicyMapper policyMapper,
            ChatSecretCipher cipher,
            @Value("${maas.chat.platform.base-url:}") String platformBaseUrl,
            @Value("${maas.chat.platform.api-key:}") String platformApiKey,
            @Value("${maas.chat.platform.model:deepseek-chat}") String platformModel,
            @Value("${maas.chat.platform.temperature:0.7}") BigDecimal platformTemperature,
            @Value("${maas.chat.platform.max-tokens:2048}") int platformMaxTokens,
            @Value("${maas.chat.legacy.base-url:https://api.deepseek.com/v1}") String legacyBaseUrl,
            @Value("${maas.chat.legacy.api-key:}") String legacyApiKey,
            @Value("${maas.chat.legacy.model:deepseek-chat}") String legacyModel,
            @Value("${maas.chat.delegation-model-profile-id:}") String delegationProfileId) {
        this.profileMapper = profileMapper;
        this.policyMapper = policyMapper;
        this.cipher = cipher;
        this.platformBaseUrl = platformBaseUrl;
        this.platformApiKey = platformApiKey;
        this.platformModel = platformModel;
        this.platformTemperature = platformTemperature;
        this.platformMaxTokens = platformMaxTokens;
        this.legacyBaseUrl = legacyBaseUrl;
        this.legacyApiKey = legacyApiKey;
        this.legacyModel = legacyModel;
        this.delegationProfileId = parseId(delegationProfileId);
    }

    /**
     * 解析角色使用的 LLM 配置。
     *
     * @param tenantId 租户 ID
     * @param profile  角色卡
     * @return 配置
     */
    public ChatLlmOptions resolve(long tenantId, AgentProfilePO profile) {
        if (profile != null && "PLATFORM".equals(profile.getModelScope())) {
            return platform();
        }
        if (profile != null && profile.getModelProfileId() != null) {
            return external(tenantId, profileMapper.selectById(profile.getModelProfileId()), true);
        }
        ModelProfilePO defaultProfile = defaultExternal(tenantId);
        if (defaultProfile != null) {
            return external(tenantId, defaultProfile, false);
        }
        return platform();
    }

    /**
     * 解析租户默认配置。
     *
     * @param tenantId 租户 ID
     * @return 配置
     */
    public ChatLlmOptions resolveTenantDefault(long tenantId) {
        ModelProfilePO defaultProfile = defaultExternal(tenantId);
        if (defaultProfile != null) {
            return external(tenantId, defaultProfile, false);
        }
        return platform();
    }

    /**
     * 解析 AI 托管代理使用的模型；未配置时回退租户默认。
     *
     * @param tenantId 租户 ID
     * @return 配置
     */
    public ChatLlmOptions resolveDelegation(long tenantId) {
        if (delegationProfileId != null) {
            ModelProfilePO profile = profileMapper.selectById(delegationProfileId);
            if (profile != null) {
                return external(tenantId, profile, true);
            }
            log.warn("[CHAT MODEL] delegation profile {} not found, fallback", delegationProfileId);
        }
        return resolveTenantDefault(tenantId);
    }

    private Long parseId(String value) {
        try {
            return value == null || value.isBlank() ? null : Long.valueOf(value.trim());
        } catch (NumberFormatException ex) {
            log.warn("[CHAT MODEL] invalid delegation profile id: {}", value);
            return null;
        }
    }

    /**
     * 租户是否允许 external。
     *
     * @param tenantId 租户 ID
     * @return 是否允许
     */
    public boolean externalEnabled(long tenantId) {
        LlmPolicyPO policy = policyMapper.selectById(tenantId);
        return policy != null && Boolean.TRUE.equals(policy.getExternalEnabled())
                && policy.getEgressAckedAt() != null;
    }

    /**
     * 平台默认配置。
     *
     * @return 配置
     */
    public ChatLlmOptions platform() {
        String baseUrl = hasText(platformBaseUrl) ? platformBaseUrl : legacyBaseUrl;
        String apiKey = hasText(platformApiKey) ? platformApiKey : legacyApiKey;
        String model = hasText(platformModel) ? platformModel : legacyModel;
        return new ChatLlmOptions("platform", baseUrl, apiKey, model,
                platformTemperature, platformMaxTokens);
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private ModelProfilePO defaultExternal(long tenantId) {
        if (!externalEnabled(tenantId)) {
            return null;
        }
        return profileMapper.selectOne(new QueryWrapper<ModelProfilePO>()
                .eq("tenant_id", tenantId)
                .eq("is_default", true));
    }

    private ChatLlmOptions external(long tenantId, ModelProfilePO profile, boolean explicit) {
        if (profile == null || !profile.getTenantId().equals(tenantId)) {
            throw new BizException(ErrorCode.NOT_FOUND, "模型配置不存在");
        }
        if (!externalEnabled(tenantId)) {
            throw new BizException(ErrorCode.FORBIDDEN, "租户尚未确认 external LLM 数据出境");
        }
        String apiKey = cipher.decrypt(profile.getApiKeyCipher());
        if (apiKey == null || apiKey.isBlank()) {
            throw new ChatLlmException(explicit ? "external 模型缺少 API Key" : "平台模型未配置 API Key",
                    true);
        }
        return new ChatLlmOptions("external", profile.getBaseUrl(), apiKey, profile.getModel(),
                profile.getTemperature(), profile.getMaxTokens());
    }
}
