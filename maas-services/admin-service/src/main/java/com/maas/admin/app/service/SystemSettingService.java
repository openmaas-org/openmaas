/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.app.service;

import com.maas.admin.app.support.SettingCipher;
import com.maas.admin.domain.entity.SystemSetting;
import com.maas.admin.domain.repository.SystemSettingRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 系统设置服务。
 *
 * <p>分层：app。敏感键加密存储、读取时脱敏；内部接口可解出明文供运行时使用。</p>
 */
@Service
public class SystemSettingService {

    /** 加密存储的键。 */
    public static final Set<String> ENCRYPTED_KEYS = Set.of("token.hf", "token.modelscope");

    private final SystemSettingRepository repository;
    private final SettingCipher cipher;
    private final AuditService auditService;

    public SystemSettingService(SystemSettingRepository repository, SettingCipher cipher,
                                AuditService auditService) {
        this.repository = repository;
        this.cipher = cipher;
        this.auditService = auditService;
    }

    /** 设置项视图。 */
    public record Item(String key, String value, boolean hasValue, boolean encrypted) {
    }

    /** 列出设置（敏感项返回掩码）。 */
    public List<Item> list(long tenantId) {
        List<Item> items = new ArrayList<>();
        for (SystemSetting setting : repository.listByTenant(tenantId)) {
            boolean encrypted = Boolean.TRUE.equals(setting.getEncrypted());
            String value = encrypted
                    ? mask(cipher.decrypt(setting.getConfigValue()))
                    : setting.getConfigValue();
            items.add(new Item(setting.getConfigKey(), value,
                    setting.getConfigValue() != null && !setting.getConfigValue().isBlank(), encrypted));
        }
        return items;
    }

    /** 读取明文值（运行时内部使用）。 */
    public String resolve(long tenantId, String key) {
        return repository.findByKey(tenantId, key).map(setting ->
                Boolean.TRUE.equals(setting.getEncrypted())
                        ? cipher.decrypt(setting.getConfigValue()) : setting.getConfigValue())
                .orElse(null);
    }

    /** 批量 upsert（值为空则跳过；敏感键加密）。 */
    @Transactional
    public List<Item> update(long tenantId, Map<String, String> values) {
        for (Map.Entry<String, String> entry : values.entrySet()) {
            String key = entry.getKey();
            String value = entry.getValue();
            if (value == null || value.isBlank()) {
                continue;
            }
            boolean encrypted = ENCRYPTED_KEYS.contains(key);
            SystemSetting setting = repository.findByKey(tenantId, key).orElseGet(() -> {
                SystemSetting created = new SystemSetting();
                created.setTenantId(tenantId);
                created.setConfigKey(key);
                return created;
            });
            setting.setEncrypted(encrypted);
            setting.setConfigValue(encrypted ? cipher.encrypt(value) : value);
            repository.upsert(setting);
        }
        auditService.record(tenantId, "update", "config", "*", null);
        return list(tenantId);
    }

    private static String mask(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        if (value.length() <= 8) {
            return "****";
        }
        return value.substring(0, 4) + "****" + value.substring(value.length() - 4);
    }
}
