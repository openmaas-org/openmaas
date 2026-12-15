/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.app.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.exception.BizException;
import com.maas.compress.adapter.web.dto.QualityReportImportRequest;
import com.maas.compress.domain.entity.QualityReport;
import com.maas.compress.domain.repository.QualityReportRepository;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 质量报告快照服务测试。 */
class QualityReportServiceTest {

    private final QualityReportRepository repository = mock(QualityReportRepository.class);
    private final ObjectMapper mapper = new ObjectMapper();
    private final QualityReportService service = new QualityReportService(repository, mapper);

    @Test
    void invalidScopeRejected() {
        QualityReportImportRequest request = new QualityReportImportRequest(
                "unknown", null, "gate", "D-029", "tracked", "1.0.0", "x",
                null, null, null, null, null, null, mapper.createObjectNode());
        assertThrows(BizException.class, () -> service.importReport(request));
    }

    @Test
    void importComputesChecksumAndSaves() {
        when(repository.findByChecksum(any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(Optional.empty());
        when(repository.save(any())).thenAnswer((inv) -> {
            QualityReport report = inv.getArgument(0);
            report.setId(1L);
            return report;
        });
        QualityReportImportRequest request = new QualityReportImportRequest(
                "global", null, "gate", "D-029", "tracked", "1.0.0", "tracker.md",
                null, null, null, null, null, null, mapper.createObjectNode().put("ok", true));

        var response = service.importReport(request);

        assertEquals(1L, response.id());
        assertEquals(64, response.checksum().length());
    }

    @Test
    void legacyGoldenReportIsMarkedUnlinked() {
        when(repository.findByChecksum(any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(Optional.empty());
        when(repository.save(any())).thenAnswer((inv) -> inv.getArgument(0));
        QualityReportImportRequest request = new QualityReportImportRequest(
                "artifact", 1L, "golden", "D-029", "pass", "1.0.0", "x",
                null, null, null, null, null, null, mapper.createObjectNode());

        var response = service.importReport(request);

        assertEquals(true, response.legacyUnlinked());
    }

    @Test
    void boundGoldenReportStoresDatasetLink() {
        when(repository.findByChecksum(any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(Optional.empty());
        when(repository.save(any())).thenAnswer((inv) -> inv.getArgument(0));
        QualityReportImportRequest request = new QualityReportImportRequest(
                "artifact", 1L, "golden", "D-029", "pass", "1.0.0", "x",
                null, 9L, "abc", "v1", 8L, "def", mapper.createObjectNode());

        var response = service.importReport(request);

        assertEquals(false, response.legacyUnlinked());
        assertEquals(9L, response.evalSetId());
        assertEquals(8L, response.calibrationDatasetId());
    }

    @Test
    void partialGoldenBindingRejected() {
        QualityReportImportRequest request = new QualityReportImportRequest(
                "artifact", 1L, "golden", "D-029", "pass", "1.0.0", "x",
                null, 9L, null, null, null, null, mapper.createObjectNode());
        assertThrows(BizException.class, () -> service.importReport(request));
    }

    @Test
    void overviewUsesGateProfileWhenMissing() {
        QualityReport gate = new QualityReport();
        gate.setId(1L);
        gate.setProfileRef("D-029");
        gate.setReportType("gate");
        gate.setScopeType("global");
        gate.setPayload("{\"gate_items\":[]}");
        gate.setChecksum("x");
        gate.setSchemaVersion("1.0.0");
        when(repository.list(any(), any(), any(), any(), any(), any(), anyInt()))
                .thenReturn(List.of(gate), List.of(gate), List.of());

        assertEquals("D-029", service.overview(null).profileRef());
    }
}
