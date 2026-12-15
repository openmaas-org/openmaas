/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.maas.node.infrastructure.persistence.po.NodePO;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * 节点 Mapper。
 *
 * <p>分层：infrastructure。</p>
 */
@Mapper
public interface NodeMapper extends BaseMapper<NodePO> {

    /** 物理删除节点（purge）。 */
    @Delete("DELETE FROM node WHERE node_id = #{nodeId}")
    int hardDeleteByNodeId(@Param("nodeId") String nodeId);
}
