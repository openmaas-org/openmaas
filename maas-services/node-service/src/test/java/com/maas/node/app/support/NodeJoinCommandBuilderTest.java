/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.app.support;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 节点接入命令时区注入测试。 */
class NodeJoinCommandBuilderTest {

    @Test
    void linuxCommandCarriesTimezone() {
        String cmd = NodeJoinCommandBuilder.linux("http://host:18080", "join-code", "UTC");
        assertTrue(cmd.contains("http://host:18080/install-node-agent.sh?join=join-code"));
        assertTrue(cmd.contains("| TZ=UTC MAAS_TZ=UTC bash"), cmd);
    }

    @Test
    void windowsCommandCarriesTimezone() {
        String cmd = NodeJoinCommandBuilder.windows("http://host:18080", "join-code", "America/Los_Angeles");
        assertTrue(cmd.contains("$env:TZ='America/Los_Angeles';$env:MAAS_TZ='America/Los_Angeles'"), cmd);
        assertTrue(cmd.contains("bootstrap-windows.ps1?join=join-code"));
    }

    @Test
    void invalidZoneFallsBackToDefault() {
        String cmd = NodeJoinCommandBuilder.linux("http://host", "c", "UTC; rm -rf /");
        assertEquals("curl -fsSL \"http://host/install-node-agent.sh?join=c\" | TZ=Asia/Shanghai MAAS_TZ=Asia/Shanghai bash", cmd);
    }
}
