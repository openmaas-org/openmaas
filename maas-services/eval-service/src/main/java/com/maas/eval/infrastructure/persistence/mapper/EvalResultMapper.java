/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.eval.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.maas.eval.infrastructure.persistence.po.EvalResultPO;
import org.apache.ibatis.annotations.Mapper;

/** 评测结果 Mapper。 */
@Mapper
public interface EvalResultMapper extends BaseMapper<EvalResultPO> {
}
