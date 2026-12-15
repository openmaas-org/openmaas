/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.maas.compress.infrastructure.persistence.po.CompressionJobPO;
import org.apache.ibatis.annotations.Mapper;

/** 压缩任务 Mapper。 */
@Mapper
public interface CompressionJobMapper extends BaseMapper<CompressionJobPO> {
}
