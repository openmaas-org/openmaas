/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.maas.node.infrastructure.persistence.po.NodeEventPO;
import org.apache.ibatis.annotations.Mapper;

/** 节点事件 Mapper。 */
@Mapper
public interface NodeEventMapper extends BaseMapper<NodeEventPO> {
}
