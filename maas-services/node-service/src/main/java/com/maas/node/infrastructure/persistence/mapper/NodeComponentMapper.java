/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.maas.node.infrastructure.persistence.po.NodeComponentPO;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/** 组件实例 Mapper。 */
@Mapper
public interface NodeComponentMapper extends BaseMapper<NodeComponentPO> {

    /** 物理删除某节点全部组件（purge）。 */
    @Delete("DELETE FROM node_component WHERE component_id = #{componentId}")
    int hardDeleteByComponentId(@Param("componentId") String componentId);

    /** 含逻辑删除的按角色计数（自愈抑制判定）。 */
    @Select("SELECT count(*) FROM node_component WHERE node_id = #{nodeId} AND role = #{role}")
    int countRoleIncludingDeleted(@Param("nodeId") String nodeId, @Param("role") String role);

    @Delete("DELETE FROM node_component WHERE node_id = #{nodeId}")
    int hardDeleteByNodeId(@Param("nodeId") String nodeId);
}
