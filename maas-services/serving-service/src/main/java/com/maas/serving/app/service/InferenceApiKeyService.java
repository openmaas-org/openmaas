/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.audit.AuditUser;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.tenant.TenantContext;
import com.maas.serving.app.support.ApiKeySupport;
import com.maas.serving.app.support.InferenceOpenAiSupport;
import com.maas.serving.domain.entity.InferenceApiKey;
import com.maas.serving.domain.repository.InferenceApiKeyRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 租户级推理 API Key 服务。
 *
 * <p>分层：app。管理面维护 Key；OpenAI 入口按哈希认证并解析租户/模型范围。</p>
 */
@Service
public class InferenceApiKeyService {

    private final InferenceApiKeyRepository repository;
    private final ObjectMapper objectMapper;

    public InferenceApiKeyService(InferenceApiKeyRepository repository, ObjectMapper objectMapper) {
        this.repository = repository;
        this.objectMapper = objectMapper;
    }

    /**
     * 创建租户级推理 Key。
     *
     * @param name         名称/用途
     * @param allowedModels 允许的模型别名；空=全部
     * @param expiresAt    过期时间；可空
     * @return Key 与一次性明文
     */
    @Transactional
    public KeyResult create(String name, List<String> allowedModels, OffsetDateTime expiresAt) {
        String normalizedName = normalizeName(name);
        if (expiresAt != null && !expiresAt.isAfter(OffsetDateTime.now())) {
            throw new BizException(ErrorCode.INVALID_PARAM, "过期时间必须晚于当前时间");
        }
        List<String> models = InferenceOpenAiSupport.normalizeAllowedModels(allowedModels);
        String rawKey = ApiKeySupport.generateOpenAi();
        InferenceApiKey key = new InferenceApiKey();
        key.setTenantId(TenantContext.getTenantId());
        key.setName(normalizedName);
        key.setKeyHash(ApiKeySupport.hash(rawKey));
        key.setKeyPrefix(ApiKeySupport.prefix(rawKey));
        key.setAllowedModelsJson(InferenceOpenAiSupport.toAllowedModelsJson(objectMapper, models));
        key.setExpiresAt(expiresAt);
        key.setCreatedBy(AuditUser.current());
        return new KeyResult(repository.save(key), rawKey);
    }

    /**
     * 轮换 Key；旧 Key 立即失效。
     *
     * @param id Key ID
     * @return Key 与一次性新明文
     */
    @Transactional
    public KeyResult rotate(Long id) {
        InferenceApiKey key = require(TenantContext.getTenantId(), id);
        String rawKey = ApiKeySupport.generateOpenAi();
        key.issue(ApiKeySupport.hash(rawKey), ApiKeySupport.prefix(rawKey));
        repository.update(key);
        return new KeyResult(key, rawKey);
    }

    /**
     * 撤销 Key。
     *
     * @param id Key ID
     * @return 更新后的 Key
     */
    @Transactional
    public InferenceApiKey revoke(Long id) {
        InferenceApiKey key = require(TenantContext.getTenantId(), id);
        if (!key.isRevoked()) {
            key.revoke();
            repository.update(key);
        }
        return key;
    }

    /** 当前租户 Key 列表。 */
    public List<InferenceApiKey> list() {
        return repository.list(TenantContext.getTenantId());
    }

    /** 解析 Key 的允许模型列表（空=全部）。 */
    public List<String> allowedModels(InferenceApiKey key) {
        return InferenceOpenAiSupport.parseAllowedModels(objectMapper, key.getAllowedModelsJson());
    }

    /**
     * 校验明文 Key 并返回认证主体。
     *
     * @param rawKey 明文 API Key
     * @return 认证主体
     */
    public Principal authenticate(String rawKey) {
        if (rawKey == null || rawKey.isBlank()) {
            throw new BizException(ErrorCode.UNAUTHORIZED, "缺少 API Key");
        }
        InferenceApiKey key = repository.findByHash(ApiKeySupport.hash(rawKey.trim()))
                .orElseThrow(() -> new BizException(ErrorCode.UNAUTHORIZED, "API Key 无效"));
        if (key.isRevoked() || key.isExpired(OffsetDateTime.now())) {
            throw new BizException(ErrorCode.UNAUTHORIZED, "API Key 已撤销或过期");
        }
        return new Principal(key.getId(), key.getTenantId(),
                InferenceOpenAiSupport.parseAllowedModels(objectMapper, key.getAllowedModelsJson()));
    }

    /**
     * 校验 Key 是否允许访问目标逻辑模型。
     *
     * @param principal 认证主体
     * @param alias     模型别名
     */
    public void requireAllowed(Principal principal, String alias) {
        if (!principal.allows(alias)) {
            throw new BizException(ErrorCode.FORBIDDEN, "API Key 无权访问模型: " + alias);
        }
    }

    /** 按当前租户与 ID 查询 Key。 */
    public InferenceApiKey require(Long tenantId, Long id) {
        return repository.findById(tenantId, id)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "推理 API Key 不存在: " + id));
    }

    private String normalizeName(String raw) {
        String value = raw == null ? "" : raw.trim();
        if (value.isBlank() || value.length() > 128) {
            throw new BizException(ErrorCode.INVALID_PARAM, "Key 名称不能为空且最长 128");
        }
        return value;
    }

    /** Key 创建/轮换结果（含一次性明文）。 */
    public record KeyResult(InferenceApiKey key, String apiKeyOnce) {
    }

    /** OpenAI 入口认证主体。 */
    public record Principal(Long keyId, Long tenantId, List<String> allowedModels) {
        /** 是否允许访问指定模型别名；空范围=租户全部别名。 */
        public boolean allows(String alias) {
            if (allowedModels == null || allowedModels.isEmpty()) {
                return true;
            }
            return allowedModels.stream().anyMatch(item -> item.equals(alias));
        }
    }

    /** 供日志输出的 Key 标识（不泄露明文）。 */
    public static String logId(Principal principal) {
        return principal == null ? "anonymous" : String.valueOf(principal.keyId());
    }
}
