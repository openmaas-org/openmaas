/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.assistant.app.service;

import com.maas.assistant.adapter.web.dto.ModelConfigRequest;
import com.maas.assistant.adapter.web.dto.ModelConfigResponse;
import com.maas.assistant.app.port.LlmOptions;
import com.maas.assistant.app.support.SecretCipher;
import com.maas.assistant.app.support.SensitiveMasker;
import com.maas.assistant.domain.entity.ModelConfig;
import com.maas.assistant.domain.repository.ModelConfigRepository;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.tenant.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 模型配置服务：系统级默认 + 租户级覆盖，API Key 加密存取。
 *
 * <p>分层：app。解析优先级：租户行 → 系统行(tenant_id=0) → 内置默认。</p>
 */
@Service
public class ModelConfigService {

    private static final Logger log = LoggerFactory.getLogger(ModelConfigService.class);

    private final ModelConfigRepository repository;
    private final SecretCipher cipher;
    private final String defaultProvider;
    private final String defaultBaseUrl;
    private final String defaultModel;

    public ModelConfigService(ModelConfigRepository repository,
                              SecretCipher cipher,
                              @Value("${maas.assistant.default-provider:openai}") String defaultProvider,
                              @Value("${maas.assistant.default-base-url:}") String defaultBaseUrl,
                              @Value("${maas.assistant.default-model:}") String defaultModel) {
        this.repository = repository;
        this.cipher = cipher;
        this.defaultProvider = defaultProvider;
        this.defaultBaseUrl = defaultBaseUrl;
        this.defaultModel = defaultModel;
    }

    /**
     * 查询生效配置（租户覆盖 → 系统默认 → 内置默认）。
     *
     * @param provider 提供方标识，可空
     * @return 配置视图（不含明文密钥）
     */
    public ModelConfigResponse effective(String provider) {
        String key = provider == null || provider.isBlank() ? defaultProvider : provider;
        ModelConfig tenant = repository.findByProvider(key).orElse(null);
        if (tenant != null) {
            return toResponse(tenant, "tenant");
        }
        ModelConfig system = repository.findSystemDefault(key).orElse(null);
        if (system != null) {
            return toResponse(system, "system");
        }
        return new ModelConfigResponse(null, TenantContext.getTenantId(), key, defaultBaseUrl,
                "", false, defaultModel, 0.7, 2048, true, "none", cipher.isEnabled(), null);
    }

    /**
     * 保存当前租户的模型配置（upsert）。
     *
     * @param request 保存请求
     * @return 保存后的生效配置
     * @throws BizException 参数非法 40000
     */
    @Transactional
    public ModelConfigResponse save(ModelConfigRequest request) {
        String provider = request.provider() == null || request.provider().isBlank()
                ? defaultProvider : request.provider();
        if (request.baseUrl() == null || request.baseUrl().isBlank()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "baseUrl 不能为空");
        }
        if (request.model() == null || request.model().isBlank()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "model 不能为空");
        }
        ModelConfig config = repository.findByProvider(provider).orElseGet(() -> newConfig(provider));
        config.setBaseUrl(request.baseUrl().trim());
        config.setModel(request.model().trim());
        config.setTemperature(request.temperature() == null ? 0.7 : request.temperature());
        config.setMaxTokens(request.maxTokens() == null ? 2048 : request.maxTokens());
        config.setIsDefault(request.isDefault() == null || request.isDefault());
        if (request.apiKey() != null && !request.apiKey().isBlank()) {
            config.setApiKeyCipher(cipher.encrypt(request.apiKey().trim()));
        }
        if (config.getId() == null) {
            repository.save(config);
        } else {
            repository.update(config);
        }
        log.info("[ASSISTANT] model-config saved tenant={} provider={} model={} hasKey={}",
                config.getTenantId(), provider, config.getModel(), config.getApiKeyCipher() != null);
        return effective(provider);
    }

    /**
     * 解析用于调用大模型的参数（含明文 Key，仅内存传递）。
     *
     * @param provider 提供方标识，可空
     * @return 调用参数；无配置返回 null
     */
    public LlmOptions resolveOptions(String provider) {
        String key = provider == null || provider.isBlank() ? defaultProvider : provider;
        ModelConfig config = repository.findByProvider(key)
                .orElseGet(() -> repository.findSystemDefault(key).orElse(null));
        if (config != null) {
            return new LlmOptions(config.getBaseUrl(), cipher.decrypt(config.getApiKeyCipher()),
                    config.getModel(), config.getTemperature(), config.getMaxTokens());
        }
        if (defaultBaseUrl == null || defaultBaseUrl.isBlank()
                || defaultModel == null || defaultModel.isBlank()) {
            return null;
        }
        return new LlmOptions(defaultBaseUrl, null, defaultModel, 0.7, 2048);
    }

    private ModelConfig newConfig(String provider) {
        ModelConfig config = new ModelConfig();
        config.setTenantId(TenantContext.getTenantId());
        config.setProvider(provider);
        return config;
    }

    private ModelConfigResponse toResponse(ModelConfig config, String source) {
        String plainKey = cipher.decrypt(config.getApiKeyCipher());
        boolean hasKey = config.getApiKeyCipher() != null && !config.getApiKeyCipher().isBlank();
        return new ModelConfigResponse(config.getId(), config.getTenantId(), config.getProvider(),
                config.getBaseUrl(), SensitiveMasker.maskApiKey(plainKey), hasKey, config.getModel(),
                config.getTemperature(), config.getMaxTokens(), config.getIsDefault(), source,
                cipher.isEnabled(), config.getUpdatedAt());
    }
}
