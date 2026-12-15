/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.maas.compress.infrastructure.persistence.po.QualityReportPO;
import org.apache.ibatis.annotations.Mapper;

/** 质量报告快照 Mapper。 */
@Mapper
public interface QualityReportMapper extends BaseMapper<QualityReportPO> {
}
