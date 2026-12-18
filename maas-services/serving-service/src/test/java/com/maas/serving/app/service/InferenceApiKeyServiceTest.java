package com.maas.serving.app.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.tenant.TenantContext;
import com.maas.serving.app.support.ApiKeySupport;
import com.maas.serving.domain.entity.InferenceApiKey;
import com.maas.serving.domain.repository.InferenceApiKeyRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class InferenceApiKeyServiceTest {

    private final InferenceApiKeyRepository repository = mock(InferenceApiKeyRepository.class);
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final InferenceApiKeyService service =
            new InferenceApiKeyService(repository, objectMapper);

    @BeforeEach
    void setUp() {
        TenantContext.set(7L);
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    @DisplayName("创建 Key 返回一次明文且只存哈希与模型范围")
    void createStoresHashAndAllowedModels() {
        when(repository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        InferenceApiKeyService.KeyResult result =
                service.create("reporting", List.of("model-a", "model-b"), null);

        assertTrue(result.apiKeyOnce().startsWith("sk-maas_"));
        assertEquals(7L, result.key().getTenantId());
        assertEquals(ApiKeySupport.hash(result.apiKeyOnce()), result.key().getKeyHash());
        assertEquals(List.of("model-a", "model-b"), service.allowedModels(result.key()));
        verify(repository).save(any());
    }

    @Test
    @DisplayName("认证成功并校验模型范围")
    void authenticateAndCheckAllowedModels() {
        String raw = "sk-maas-demo";
        InferenceApiKey key = key(raw);
        when(repository.findByHash(ApiKeySupport.hash(raw))).thenReturn(java.util.Optional.of(key));

        InferenceApiKeyService.Principal principal = service.authenticate(raw);

        assertEquals(3L, principal.tenantId());
        assertTrue(principal.allows("model-a"));
        assertFalse(principal.allows("model-b"));
        service.requireAllowed(principal, "model-a");
        BizException ex = assertThrows(BizException.class,
                () -> service.requireAllowed(principal, "model-b"));
        assertEquals(ErrorCode.FORBIDDEN, ex.getErrorCode());
    }

    @Test
    @DisplayName("已撤销或过期 Key 认证失败")
    void rejectRevokedAndExpiredKeys() {
        String raw = "sk-maas-revoked";
        InferenceApiKey revoked = key(raw);
        revoked.setRevokedAt(OffsetDateTime.now());
        when(repository.findByHash(ApiKeySupport.hash(raw)))
                .thenReturn(java.util.Optional.of(revoked));

        BizException revokedEx = assertThrows(BizException.class, () -> service.authenticate(raw));
        assertEquals(ErrorCode.UNAUTHORIZED, revokedEx.getErrorCode());

        InferenceApiKey expired = key("sk-maas-expired");
        expired.setExpiresAt(OffsetDateTime.now().minusMinutes(1));
        when(repository.findByHash(ApiKeySupport.hash("sk-maas-expired")))
                .thenReturn(java.util.Optional.of(expired));
        BizException expiredEx = assertThrows(BizException.class,
                () -> service.authenticate("sk-maas-expired"));
        assertEquals(ErrorCode.UNAUTHORIZED, expiredEx.getErrorCode());
    }

    @Test
    @DisplayName("轮换替换哈希并清除撤销状态，撤销幂等")
    void rotateAndRevoke() {
        InferenceApiKey key = key("sk-maas-old");
        key.setRevokedAt(OffsetDateTime.now());
        when(repository.findById(7L, 9L)).thenReturn(java.util.Optional.of(key));

        InferenceApiKeyService.KeyResult rotated = service.rotate(9L);
        assertTrue(rotated.apiKeyOnce().startsWith("sk-maas_"));
        assertEquals(ApiKeySupport.hash(rotated.apiKeyOnce()), key.getKeyHash());
        assertTrue(key.getRevokedAt() == null);
        verify(repository).update(key);

        service.revoke(9L);
        assertTrue(key.isRevoked());
    }

    private InferenceApiKey key(String raw) {
        InferenceApiKey key = new InferenceApiKey();
        key.setId(9L);
        key.setTenantId(3L);
        key.setKeyHash(ApiKeySupport.hash(raw));
        key.setAllowedModelsJson("[\"model-a\"]");
        return key;
    }
}
