/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.maas.pipeline.infrastructure.persistence.po.PipelinePreflightSnapshotPO;
import org.apache.ibatis.annotations.Mapper;

/**
 * 预检快照 Mapper。
 *
 * <p>分层：infrastructure。</p>
 */
@Mapper
public interface PipelinePreflightMapper extends BaseMapper<PipelinePreflightSnapshotPO> {
}
