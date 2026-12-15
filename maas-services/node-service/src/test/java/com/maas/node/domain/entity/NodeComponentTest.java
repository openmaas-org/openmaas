/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.domain.entity;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 组件服务/作业分类。 */
class NodeComponentTest {

    @Test
    void classifiesJobByNameAndRestartPolicy() {
        NodeComponent job = new NodeComponent();
        job.setName("maas-job-2110000000000000001");
        job.setComponentId("2110000000000000001");
        assertTrue(job.isJob());
        assertEquals("2110000000000000001", job.jobId());

        NodeComponent oneShot = new NodeComponent();
        oneShot.setName("trainer");
        oneShot.setRestartPolicy("no");
        assertTrue(oneShot.isJob());

        NodeComponent service = new NodeComponent();
        service.setName("model-server");
        service.setRestartPolicy("unless-stopped");
        assertFalse(service.isJob());
    }
}
