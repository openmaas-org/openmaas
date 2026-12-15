/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 构建器在线探测。 */
class BuilderPresenceServiceTest {

    @Test
    void touchAndList() {
        BuilderPresenceService svc = new BuilderPresenceService(30);
        svc.touch(null, "http");
        svc.touch("node-a", "http");
        svc.touch("node-b", "ws");
        var list = svc.list();
        assertEquals(2, list.size());
        assertTrue(list.stream().allMatch(BuilderPresenceService.Status::online));
    }
}
