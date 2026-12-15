/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.maas.serving.infrastructure.persistence.po.InferenceInstancePO;
import org.apache.ibatis.annotations.Mapper;

/**
 * 推理实例 Mapper。
 *
 * <p>分层：infrastructure。</p>
 */
@Mapper
public interface InferenceInstanceMapper extends BaseMapper<InferenceInstancePO> {
}
