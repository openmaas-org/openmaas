/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.app.service;

import com.maas.admin.domain.entity.AlertEvent;
import com.maas.admin.domain.repository.AlertRepository;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 告警查询/确认服务。
 *
 * <p>分层：app。</p>
 */
@Service
public class AlertService {

    private final AlertRepository repository;

    public AlertService(AlertRepository repository) {
        this.repository = repository;
    }

    /** 列表。 */
    public List<AlertEvent> list(long tenantId, boolean onlyUnacknowledged) {
        return repository.list(tenantId, onlyUnacknowledged);
    }

    /** 确认。 */
    public void acknowledge(Long id) {
        repository.acknowledge(id);
    }
}
