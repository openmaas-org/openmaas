/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.domain.entity;

import com.maas.basemodel.domain.vo.AssetVariantStatus;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 变体可调度判定：ready，或 warn 且已人工确认。 */
class ModelAssetVariantSchedulableTest {

    private static ModelAssetVariant variant(AssetVariantStatus status, String disposition) {
        ModelAssetVariant v = new ModelAssetVariant();
        v.setStatus(status);
        v.setDisposition(disposition);
        return v;
    }

    @Test
    void readyIsSchedulable() {
        assertTrue(variant(AssetVariantStatus.READY, "allow").schedulable());
    }

    @Test
    void warnRequiresAck() {
        ModelAssetVariant v = variant(AssetVariantStatus.WARN, "warn");
        assertFalse(v.schedulable());
        assertTrue(v.awaitingAck());
        v.setAckedAt(OffsetDateTime.now());
        assertTrue(v.schedulable());
        assertFalse(v.awaitingAck());
    }

    @Test
    void blockedAndQuarantinedNeverSchedulable() {
        assertFalse(variant(AssetVariantStatus.BLOCKED, "block").schedulable());
        assertFalse(variant(AssetVariantStatus.QUARANTINED, "quarantine").schedulable());
        assertFalse(variant(AssetVariantStatus.FAILED, "block").schedulable());
    }

    @Test
    void readyWithBlockDispositionNotSchedulable() {
        assertFalse(variant(AssetVariantStatus.READY, "block").schedulable());
    }

    @Test
    void componentNeverSchedulable() {
        ModelAssetVariant v = variant(AssetVariantStatus.READY, "allow");
        v.setRole("component");
        assertFalse(v.schedulable());
        // 模型角色默认可调度
        assertTrue(variant(AssetVariantStatus.READY, "allow").schedulable());
    }
}
