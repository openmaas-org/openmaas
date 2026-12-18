package com.maas.serving.app.service;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.tenant.TenantContext;
import com.maas.serving.domain.entity.InferenceInstance;
import com.maas.serving.domain.entity.InferenceModelAlias;
import com.maas.serving.domain.entity.InferenceRoute;
import com.maas.serving.domain.repository.InferenceInstanceRepository;
import com.maas.serving.domain.repository.InferenceModelAliasRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class InferenceModelAliasServiceTest {

    private final InferenceModelAliasRepository aliasRepository = mock(InferenceModelAliasRepository.class);
    private final InferenceInstanceRepository instanceRepository = mock(InferenceInstanceRepository.class);
    private final InferenceRouteService routeService = mock(InferenceRouteService.class);
    private final InferenceModelAliasService service =
            new InferenceModelAliasService(aliasRepository, instanceRepository, routeService);

    @BeforeEach
    void setUp() {
        TenantContext.set(0L);
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    @DisplayName("解析端点别名")
    void resolveEndpointAlias() {
        InferenceModelAlias alias = alias("demo", InferenceModelAlias.TARGET_ENDPOINT, 11L);
        when(aliasRepository.findByAlias(0L, "demo")).thenReturn(Optional.of(alias));
        when(instanceRepository.findById(11L)).thenReturn(Optional.of(new InferenceInstance()));

        InferenceModelAliasService.Resolved result = service.resolve(0L, "demo");

        assertEquals(11L, result.targetId());
        assertTrue(result.endpoint());
    }

    @Test
    @DisplayName("解析路由别名")
    void resolveRouteAlias() {
        InferenceModelAlias alias = alias("canary-demo", InferenceModelAlias.TARGET_ROUTE, 22L);
        when(aliasRepository.findByAlias(0L, "canary-demo")).thenReturn(Optional.of(alias));
        when(routeService.get(22L)).thenReturn(new InferenceRoute());

        InferenceModelAliasService.Resolved result = service.resolve(0L, "canary-demo");

        assertEquals(22L, result.targetId());
        assertEquals(InferenceModelAlias.TARGET_ROUTE, result.targetType());
    }

    @Test
    @DisplayName("停用或缺失别名返回 404")
    void rejectMissingOrDisabledAlias() {
        InferenceModelAlias disabled = alias("disabled", InferenceModelAlias.TARGET_ENDPOINT, 11L);
        disabled.setEnabled(false);
        when(aliasRepository.findByAlias(0L, "disabled")).thenReturn(Optional.of(disabled));

        BizException ex = assertThrows(BizException.class, () -> service.resolve(0L, "disabled"));
        assertEquals(ErrorCode.NOT_FOUND, ex.getErrorCode());
    }

    @Test
    @DisplayName("创建别名校验重复与目标存在")
    void createValidatesDuplicate() {
        when(aliasRepository.findByAlias(0L, "demo"))
                .thenReturn(Optional.of(alias("demo", InferenceModelAlias.TARGET_ENDPOINT, 1L)));

        BizException ex = assertThrows(BizException.class,
                () -> service.create("demo", "endpoint", 1L, "dup"));
        assertEquals(ErrorCode.INVALID_PARAM, ex.getErrorCode());
    }

    private InferenceModelAlias alias(String name, String targetType, Long targetId) {
        InferenceModelAlias alias = new InferenceModelAlias();
        alias.setTenantId(0L);
        alias.setAlias(name);
        alias.setTargetType(targetType);
        alias.setTargetId(targetId);
        alias.setEnabled(true);
        return alias;
    }
}
