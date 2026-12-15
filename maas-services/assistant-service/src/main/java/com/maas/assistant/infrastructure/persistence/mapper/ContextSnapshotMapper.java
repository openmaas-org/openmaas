/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.assistant.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.maas.assistant.infrastructure.persistence.po.ContextSnapshotPO;
import org.apache.ibatis.annotations.Mapper;

/**
 * 上下文快照 Mapper。
 *
 * <p>分层：infrastructure。租户条件由 MyBatis-Plus 租户拦截器自动注入。</p>
 */
@Mapper
public interface ContextSnapshotMapper extends BaseMapper<ContextSnapshotPO> {
}
