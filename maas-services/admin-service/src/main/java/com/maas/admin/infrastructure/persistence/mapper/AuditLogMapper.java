/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.maas.admin.infrastructure.persistence.po.AuditLogPO;
import org.apache.ibatis.annotations.Mapper;

/**
 * 审计日志 Mapper。
 *
 * <p>分层：infrastructure。</p>
 */
@Mapper
public interface AuditLogMapper extends BaseMapper<AuditLogPO> {
}
