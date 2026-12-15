/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.app.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.exception.BizException;
import com.maas.compress.domain.port.CatalogClient;
import com.maas.compress.domain.repository.CompressionJobRepository;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 压缩校准集用途与扫描处置守卫。 */
class CompressJobCalibrationGuardTest {

    private final CatalogClient catalog = mock(CatalogClient.class);
    private final CompressJobCommandService service = new CompressJobCommandService(
            mock(CompressionJobRepository.class), catalog,
            mock(CompressJobDispatchService.class), mock(CompressionPlanService.class),
            new ObjectMapper());

    @Test
    void rejectsBlockedCalibrationDataset() {
        when(catalog.requireDataset(1L)).thenReturn(item("calibration", "block"));
        assertThrows(BizException.class, () -> service.assertCalibrationAvailable(1L));
    }

    @Test
    void rejectsQuarantinedCalibrationDataset() {
        when(catalog.requireDataset(2L)).thenReturn(item("calibration", "quarantine"));
        assertThrows(BizException.class, () -> service.assertCalibrationAvailable(2L));
    }

    @Test
    void rejectsNonCalibrationPurpose() {
        when(catalog.requireDataset(3L)).thenReturn(item("golden", null));
        assertThrows(BizException.class, () -> service.assertCalibrationAvailable(3L));
    }

    @Test
    void acceptsCalibrationPurpose() {
        when(catalog.requireDataset(4L)).thenReturn(item("calibration", "allow"));
        assertDoesNotThrow(() -> service.assertCalibrationAvailable(4L));
    }

    @Test
    void acceptsLegacyUnclassifiedDataset() {
        when(catalog.requireDataset(5L)).thenReturn(item(null, null));
        assertDoesNotThrow(() -> service.assertCalibrationAvailable(5L));
    }

    private static CatalogClient.CatalogItem item(String purpose, String disposition) {
        return new CatalogClient.CatalogItem("dataset", 1L, "calib", "available",
                "s3://maas-datasets/calib.jsonl", null, null, purpose, disposition);
    }
}
