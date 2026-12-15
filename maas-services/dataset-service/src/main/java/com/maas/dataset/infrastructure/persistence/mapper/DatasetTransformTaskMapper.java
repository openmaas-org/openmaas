/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.maas.dataset.infrastructure.persistence.po.DatasetTransformTaskPO;
import org.apache.ibatis.annotations.Mapper;

/** 数据集派生处理任务 Mapper。 */
@Mapper
public interface DatasetTransformTaskMapper extends BaseMapper<DatasetTransformTaskPO> {
}
