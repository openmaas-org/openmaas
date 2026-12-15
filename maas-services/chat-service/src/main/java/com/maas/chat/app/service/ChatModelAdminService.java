/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.app.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.chat.adapter.web.dto.AllowlistRequest;
import com.maas.chat.adapter.web.dto.LlmAuditView;
import com.maas.chat.adapter.web.dto.LlmPolicyView;
import com.maas.chat.adapter.web.dto.LlmTestResult;
import com.maas.chat.adapter.web.dto.ModelProfileRequest;
import com.maas.chat.adapter.web.dto.ModelProfileView;
import com.maas.chat.adapter.web.dto.RoleModelRequest;
import com.maas.chat.adapter.web.dto.RoleModelView;
import com.maas.chat.app.port.ChatLlmClient;
import com.maas.chat.app.port.ChatLlmMessage;
import com.maas.chat.app.port.ChatLlmOptions;
import com.maas.chat.app.port.ChatLlmResult;
import com.maas.chat.app.support.ChatSecretCipher;
import com.maas.chat.infrastructure.persistence.mapper.AgentProfileMapper;
import com.maas.chat.infrastructure.persistence.mapper.AllowlistMapper;
import com.maas.chat.infrastructure.persistence.mapper.LlmAuditMapper;
import com.maas.chat.infrastructure.persistence.mapper.LlmPolicyMapper;
import com.maas.chat.infrastructure.persistence.mapper.ModelProfileMapper;
import com.maas.chat.infrastructure.persistence.mapper.ParticipantMapper;
import com.maas.chat.infrastructure.persistence.po.AgentProfilePO;
import com.maas.chat.infrastructure.persistence.po.AllowlistPO;
import com.maas.chat.infrastructure.persistence.po.LlmAuditPO;
import com.maas.chat.infrastructure.persistence.po.LlmPolicyPO;
import com.maas.chat.infrastructure.persistence.po.ModelProfilePO;
import com.maas.chat.infrastructure.persistence.po.ParticipantPO;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.web.security.UserContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.net.URI;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** external LLM 租户配置、allowlist 与审计。 */
@Service
public class ChatModelAdminService {

    private final ModelProfileMapper profileMapper;
    private final LlmPolicyMapper policyMapper;
    private final AllowlistMapper allowlistMapper;
    private final LlmAuditMapper auditMapper;
    private final ParticipantMapper participantMapper;
    private final AgentProfileMapper agentProfileMapper;
    private final ChatSecretCipher cipher;
    private final ChatLlmClient llmClient;
    private final ObjectMapper objectMapper;

    public ChatModelAdminService(ModelProfileMapper profileMapper,
                                 LlmPolicyMapper policyMapper,
                                 AllowlistMapper allowlistMapper,
                                 LlmAuditMapper auditMapper,
                                 ParticipantMapper participantMapper,
                                 AgentProfileMapper agentProfileMapper,
                                 ChatSecretCipher cipher,
                                 ChatLlmClient llmClient,
                                 ObjectMapper objectMapper) {
        this.profileMapper = profileMapper;
        this.policyMapper = policyMapper;
        this.allowlistMapper = allowlistMapper;
        this.auditMapper = auditMapper;
        this.participantMapper = participantMapper;
        this.agentProfileMapper = agentProfileMapper;
        this.cipher = cipher;
        this.llmClient = llmClient;
        this.objectMapper = objectMapper;
    }

    /** 读取租户策略。 */
    public LlmPolicyView policy(long tenantId) {
        LlmPolicyPO policy = policyMapper.selectById(tenantId);
        return policy == null ? new LlmPolicyView(false, null, null)
                : new LlmPolicyView(Boolean.TRUE.equals(policy.getExternalEnabled()),
                policy.getEgressAckedAt(), policy.getAckedBy());
    }

    /** 确认/关闭 external 数据出境。 */
    @Transactional
    public LlmPolicyView ack(long tenantId, long userId, boolean enabled) {
        LlmPolicyPO policy = policyMapper.selectById(tenantId);
        if (policy == null) {
            policy = new LlmPolicyPO();
            policy.setTenantId(tenantId);
            policy.setExternalEnabled(enabled);
            policy.setEgressAckedAt(enabled ? OffsetDateTime.now() : null);
            policy.setAckedBy(enabled ? userId : null);
            policy.setUpdatedAt(OffsetDateTime.now());
            policyMapper.insert(policy);
        } else {
            policy.setExternalEnabled(enabled);
            if (enabled) {
                policy.setEgressAckedAt(OffsetDateTime.now());
                policy.setAckedBy(userId);
            }
            policy.setUpdatedAt(OffsetDateTime.now());
            policyMapper.updateById(policy);
        }
        audit(tenantId, enabled ? "policy.enable" : "policy.disable", Map.of("enabled", enabled));
        return policy(tenantId);
    }

    /** 列出 external 配置。 */
    public List<ModelProfileView> profiles(long tenantId) {
        List<ModelProfilePO> rows = profileMapper.selectList(new QueryWrapper<ModelProfilePO>()
                .eq("tenant_id", tenantId)
                .orderByDesc("is_default")
                .orderByDesc("updated_at"));
        List<ModelProfileView> result = new ArrayList<>(rows.size());
        for (ModelProfilePO row : rows) {
            result.add(view(row));
        }
        return result;
    }

    /** 创建 external 配置。 */
    @Transactional
    public ModelProfileView create(long tenantId, long userId, ModelProfileRequest request) {
        requireExternal(tenantId);
        if (request.apiKey() == null || request.apiKey().isBlank()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "API Key 不能为空");
        }
        String baseUrl = normalizeBaseUrl(request.baseUrl());
        validateHost(baseUrl);
        ModelProfilePO profile = new ModelProfilePO();
        profile.setTenantId(tenantId);
        profile.setName(request.name().trim());
        profile.setProvider("external");
        profile.setBaseUrl(baseUrl);
        profile.setModel(request.model().trim());
        profile.setApiKeyCipher(cipher.encrypt(request.apiKey().trim()));
        profile.setTemperature(request.temperature() == null ? new BigDecimal("0.70") : request.temperature());
        profile.setMaxTokens(request.maxTokens() == null ? 2048 : request.maxTokens());
        profile.setIsDefault(false);
        profile.setCreatedBy(userId);
        profile.setUpdatedBy(userId);
        profile.setVersion(0);
        profileMapper.insert(profile);
        audit(tenantId, "profile.create", Map.of("profileId", profile.getId(), "host", host(profile.getBaseUrl())));
        return view(profile);
    }

    /** 更新 external 配置。 */
    @Transactional
    public ModelProfileView update(long tenantId, long userId, long id, ModelProfileRequest request) {
        requireExternal(tenantId);
        ModelProfilePO profile = requireProfile(tenantId, id);
        String baseUrl = normalizeBaseUrl(request.baseUrl());
        validateHost(baseUrl);
        profile.setName(request.name().trim());
        profile.setBaseUrl(baseUrl);
        profile.setModel(request.model().trim());
        if (request.apiKey() != null && !request.apiKey().isBlank()) {
            profile.setApiKeyCipher(cipher.encrypt(request.apiKey().trim()));
        }
        if (request.temperature() != null) {
            profile.setTemperature(request.temperature());
        }
        if (request.maxTokens() != null) {
            profile.setMaxTokens(request.maxTokens());
        }
        profile.setUpdatedBy(userId);
        profileMapper.updateById(profile);
        audit(tenantId, "profile.update", Map.of("profileId", id, "host", host(profile.getBaseUrl())));
        return view(profile);
    }

    /** 删除 external 配置。 */
    @Transactional
    public void delete(long tenantId, long userId, long id) {
        ModelProfilePO profile = requireProfile(tenantId, id);
        profileMapper.deleteById(id);
        audit(tenantId, "profile.delete", Map.of("profileId", id, "name", profile.getName()));
    }

    /** 设为租户默认。 */
    @Transactional
    public void setDefault(long tenantId, long userId, long id) {
        requireExternal(tenantId);
        requireProfile(tenantId, id);
        List<ModelProfilePO> rows = profileMapper.selectList(new QueryWrapper<ModelProfilePO>()
                .eq("tenant_id", tenantId));
        for (ModelProfilePO row : rows) {
            if (Boolean.TRUE.equals(row.getIsDefault()) && !row.getId().equals(id)) {
                row.setIsDefault(false);
                row.setUpdatedBy(userId);
                profileMapper.updateById(row);
            }
        }
        ModelProfilePO target = requireProfile(tenantId, id);
        if (!Boolean.TRUE.equals(target.getIsDefault())) {
            target.setIsDefault(true);
            target.setUpdatedBy(userId);
            profileMapper.updateById(target);
        }
        audit(tenantId, "profile.default", Map.of("profileId", id));
    }

    /** 连通性测试。 */
    public LlmTestResult test(long tenantId, long userId, long id) {
        ModelProfilePO profile = requireProfile(tenantId, id);
        long start = System.currentTimeMillis();
        try {
            ChatLlmOptions options = new ChatLlmOptions("external", profile.getBaseUrl(),
                    cipher.decrypt(profile.getApiKeyCipher()), profile.getModel(),
                    profile.getTemperature(), profile.getMaxTokens());
            ChatLlmResult result = llmClient.stream(
                    List.of(new ChatLlmMessage("user", "ping")), options, delta -> {
                    });
            audit(tenantId, "profile.test", Map.of("profileId", id, "ok", true));
            return new LlmTestResult(true, result.latencyMs(), "连接成功");
        } catch (Exception ex) {
            audit(tenantId, "profile.test", Map.of("profileId", id, "ok", false));
            return new LlmTestResult(false, System.currentTimeMillis() - start,
                    ex.getMessage() == null ? "连接失败" : ex.getMessage());
        }
    }

    /** 角色模型选择列表。 */
    public List<RoleModelView> roles(long tenantId) {
        List<ParticipantPO> bots = participantMapper.selectList(new QueryWrapper<ParticipantPO>()
                .eq("tenant_id", tenantId)
                .eq("kind", "BOT")
                .eq("deleted", 0));
        List<RoleModelView> result = new ArrayList<>(bots.size());
        for (ParticipantPO bot : bots) {
            AgentProfilePO profile = agentProfileMapper.selectOne(new QueryWrapper<AgentProfilePO>()
                    .eq("tenant_id", tenantId)
                    .eq("participant_id", bot.getId()));
            ModelProfilePO model = profile == null || profile.getModelProfileId() == null
                    ? null : profileMapper.selectById(profile.getModelProfileId());
            String scope = profile == null || profile.getModelScope() == null
                    ? (model == null ? "TENANT_DEFAULT" : "EXTERNAL")
                    : profile.getModelScope();
            if (modelProfileId(profile) != null && !"EXTERNAL".equals(scope)) {
                scope = "EXTERNAL";
            }
            result.add(new RoleModelView(bot.getId(), bot.getCode(), bot.getDisplayName(),
                    scope, modelProfileId(profile), model == null ? null : model.getName(),
                    profile == null ? null : profile.getSystemPrompt(),
                    profile == null || profile.getMaxReplyChars() == null
                            ? 300 : profile.getMaxReplyChars(),
                    profile != null && Boolean.TRUE.equals(profile.getAllowTables()),
                    profile == null ? null : profile.getRoleSpec(),
                    profile == null ? null : profile.getLanguagePolicy()));
        }
        return result;
    }

    /** 设置角色模型。 */
    @Transactional
    public void selectRole(long tenantId, long userId, long participantId, RoleModelRequest request) {
        AgentProfilePO profile = agentProfileMapper.selectOne(new QueryWrapper<AgentProfilePO>()
                .eq("tenant_id", tenantId)
                .eq("participant_id", participantId));
        if (profile == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "角色不存在");
        }
        String provider = request.provider();
        Long modelProfileId = null;
        if ("EXTERNAL".equals(provider)) {
            requireExternal(tenantId);
            if (request.modelProfileId() == null) {
                throw new BizException(ErrorCode.INVALID_PARAM, "请选择 external 配置");
            }
            requireProfile(tenantId, request.modelProfileId());
            modelProfileId = request.modelProfileId();
        } else if (!"PLATFORM".equals(provider) && !"TENANT_DEFAULT".equals(provider)) {
            throw new BizException(ErrorCode.INVALID_PARAM, "不支持的模型范围");
        }
        agentProfileMapper.update(null, new LambdaUpdateWrapper<AgentProfilePO>()
                .eq(AgentProfilePO::getId, profile.getId())
                .eq(AgentProfilePO::getTenantId, tenantId)
                .set(AgentProfilePO::getModelProfileId, modelProfileId)
                .set(AgentProfilePO::getModelScope, provider)
                .set(AgentProfilePO::getUpdatedAt, OffsetDateTime.now()));
        audit(tenantId, "role.model", Map.of("participantId", participantId,
                "provider", provider));
    }

    private Long modelProfileId(AgentProfilePO profile) {
        return profile == null ? null : profile.getModelProfileId();
    }

    /** 更新角色人设与回复规则。 */
    @Transactional
    public void updatePersona(long tenantId, long userId, long participantId,
                              com.maas.chat.adapter.web.dto.RolePersonaRequest request) {
        AgentProfilePO profile = agentProfileMapper.selectOne(new QueryWrapper<AgentProfilePO>()
                .eq("tenant_id", tenantId)
                .eq("participant_id", participantId));
        if (profile == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "角色不存在");
        }
        String prompt = request.systemPrompt() == null ? "" : request.systemPrompt().trim();
        if (prompt.isBlank()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "角色人设不能为空");
        }
        agentProfileMapper.update(null, new LambdaUpdateWrapper<AgentProfilePO>()
                .eq(AgentProfilePO::getId, profile.getId())
                .eq(AgentProfilePO::getTenantId, tenantId)
                .set(AgentProfilePO::getSystemPrompt, prompt)
                .set(AgentProfilePO::getMaxReplyChars,
                        request.maxReplyChars() == null ? 300 : request.maxReplyChars())
                .set(AgentProfilePO::getAllowTables, Boolean.TRUE.equals(request.allowTables()))
                .set(AgentProfilePO::getRoleSpec, blankToNull(request.roleSpec()))
                .set(AgentProfilePO::getLanguagePolicy, blankToNull(request.languagePolicy()))
                .set(AgentProfilePO::getUpdatedAt, OffsetDateTime.now()));
        audit(tenantId, "role.persona", Map.of("participantId", participantId,
                "maxReplyChars", request.maxReplyChars() == null ? 300 : request.maxReplyChars(),
                "allowTables", Boolean.TRUE.equals(request.allowTables())));
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    /** 平台 allowlist。 */
    public List<String> allowlist() {
        return allowlistMapper.selectList(new QueryWrapper<AllowlistPO>().orderByAsc("host"))
                .stream().map(AllowlistPO::getHost).toList();
    }

    /** 增加 allowlist。 */
    @Transactional
    public void addAllowlist(long userId, AllowlistRequest request) {
        String host = normalizeHost(request.host());
        AllowlistPO existing = allowlistMapper.selectOne(new QueryWrapper<AllowlistPO>()
                .eq("host", host));
        if (existing != null) {
            return;
        }
        AllowlistPO row = new AllowlistPO();
        row.setHost(host);
        row.setCreatedBy(userId);
        allowlistMapper.insert(row);
        audit(0, "allowlist.add", Map.of("host", host));
    }

    /** 删除 allowlist。 */
    @Transactional
    public void removeAllowlist(long userId, String host) {
        String normalized = normalizeHost(host);
        allowlistMapper.delete(new QueryWrapper<AllowlistPO>().eq("host", normalized));
        audit(0, "allowlist.remove", Map.of("host", normalized));
    }

    /** 审计列表。 */
    public List<LlmAuditView> audits(long tenantId, int limit) {
        List<LlmAuditPO> rows = auditMapper.selectList(new QueryWrapper<LlmAuditPO>()
                .eq("tenant_id", tenantId)
                .orderByDesc("created_at")
                .last("LIMIT " + Math.min(Math.max(limit, 1), 100)));
        return rows.stream().map(row -> new LlmAuditView(row.getId(), row.getActor(),
                row.getAction(), row.getDetailJson(), row.getCreatedAt())).toList();
    }

    private ModelProfilePO requireProfile(long tenantId, long id) {
        ModelProfilePO profile = profileMapper.selectOne(new QueryWrapper<ModelProfilePO>()
                .eq("tenant_id", tenantId)
                .eq("id", id));
        if (profile == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "模型配置不存在");
        }
        return profile;
    }

    private void requireExternal(long tenantId) {
        LlmPolicyPO policy = policyMapper.selectById(tenantId);
        if (policy == null || !Boolean.TRUE.equals(policy.getExternalEnabled())
                || policy.getEgressAckedAt() == null) {
            throw new BizException(ErrorCode.FORBIDDEN, "请先确认 external LLM 数据出境");
        }
    }

    private String normalizeBaseUrl(String value) {
        if (value == null || value.isBlank()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "Base URL 不能为空");
        }
        String baseUrl = value.trim().replaceAll("/+$", "");
        try {
            URI uri = URI.create(baseUrl);
            String scheme = uri.getScheme();
            if (scheme == null || (!scheme.equalsIgnoreCase("http")
                    && !scheme.equalsIgnoreCase("https")) || uri.getHost() == null) {
                throw new IllegalArgumentException("scheme/host missing");
            }
            String path = uri.getPath() == null ? "" : uri.getPath();
            if (path.endsWith("/chat/completions") || path.endsWith("/completions")) {
                throw new BizException(ErrorCode.INVALID_PARAM,
                        "Base URL 不要包含 /chat/completions；客户端会自动追加");
            }
            return baseUrl;
        } catch (BizException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, "Base URL 非法");
        }
    }

    private void validateHost(String baseUrl) {
        String host = host(baseUrl);
        AllowlistPO allowed = allowlistMapper.selectOne(new QueryWrapper<AllowlistPO>()
                .eq("host", host));
        if (allowed == null) {
            throw new BizException(ErrorCode.FORBIDDEN, "该域名不在平台 allowlist 中");
        }
    }

    private String host(String baseUrl) {
        try {
            URI uri = URI.create(baseUrl);
            String host = uri.getHost();
            if (host == null || host.isBlank()) {
                throw new IllegalArgumentException("host missing");
            }
            return host.toLowerCase();
        } catch (Exception ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, "baseUrl 非法");
        }
    }

    private String normalizeHost(String value) {
        String text = value.trim().toLowerCase();
        if (text.contains("://")) {
            return host(text);
        }
        if (text.contains("/") || text.isBlank()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "host 非法");
        }
        return text;
    }

    private ModelProfileView view(ModelProfilePO row) {
        return new ModelProfileView(row.getId(), row.getName(), row.getProvider(), row.getBaseUrl(),
                row.getModel(), row.getApiKeyCipher() != null && !row.getApiKeyCipher().isBlank(),
                row.getTemperature(), row.getMaxTokens(), Boolean.TRUE.equals(row.getIsDefault()),
                row.getUpdatedAt());
    }

    private void audit(long tenantId, String action, Map<String, Object> detail) {
        LlmAuditPO row = new LlmAuditPO();
        row.setTenantId(tenantId);
        UserContext context = UserContext.get();
        row.setActor(context == null ? null : (context.getUsername() == null
                ? context.getUserId() : context.getUsername()));
        row.setAction(action);
        try {
            row.setDetailJson(objectMapper.writeValueAsString(new LinkedHashMap<>(detail)));
        } catch (Exception ignored) {
            row.setDetailJson(null);
        }
        auditMapper.insert(row);
    }
}
