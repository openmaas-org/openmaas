/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.service;

import com.maas.common.core.exception.BizException;
import com.maas.common.minio.MinioTemplate;
import com.maas.serving.app.support.ImageSourceFetcher;
import com.maas.serving.domain.entity.ImageGenTaskCondition;
import com.maas.serving.domain.repository.ImageGenTaskConditionRepository;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 生成参考图功能开关与模型白名单。 */
class ImageGenConditionServiceTest {

    @Test
    void disabledRejectsAllModels() {
        ImageGenConditionService service = service(false,
                "Qwen/Qwen-Image-2.1,Qwen/Qwen-Image-2.1-Turbo");
        assertThrows(BizException.class, () -> service.assertSupported("Qwen/Qwen-Image-2.1"));
    }

    @Test
    void enabledAcceptsOnlyAllowlistedModelIgnoringCase() {
        ImageGenConditionService service = service(true,
                "Qwen/Qwen-Image-2.1,Qwen/Qwen-Image-2.1-Turbo");
        service.assertSupported(" qwen/qwen-image-2.1-turbo ");
        assertEquals(2, service.allowedModels().size());
        assertThrows(BizException.class, () -> service.assertSupported("Qwen/Qwen-Image"));
    }

    @Test
    void storePersistsSubjectMetadataAndObject() throws Exception {
        ImageGenTaskConditionRepository repository = mock(ImageGenTaskConditionRepository.class);
        when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        MinioTemplate minio = mock(MinioTemplate.class);
        ImageGenConditionService service = new ImageGenConditionService(
                repository, new ImageSourceFetcher(), minio,
                true, "Qwen/Qwen-Image-2.1", "maas-app");
        BufferedImage image = new BufferedImage(512, 512, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);

        ImageGenTaskCondition condition = service.store(42L, 7L, out.toByteArray());

        assertEquals(42L, condition.getTaskId());
        assertEquals(7L, condition.getTenantId());
        assertEquals(ImageGenTaskCondition.ROLE_SUBJECT, condition.getRole());
        assertEquals(512, condition.getWidth());
        assertEquals(512, condition.getHeight());
        assertEquals("image/png", condition.getContentType());
        assertTrue(condition.getObjectKey().startsWith("conditions/imagegen/tenant-7/"));
        assertTrue(condition.getObjectKey().endsWith("/42/subject.png"));
        verify(minio).putObject(any(), any(), any(), any(Long.class), any());
    }

    private static ImageGenConditionService service(boolean enabled, String models) {
        return new ImageGenConditionService(
                mock(ImageGenTaskConditionRepository.class),
                new ImageSourceFetcher(),
                mock(MinioTemplate.class),
                enabled, models, "maas-app");
    }
}
