package com.maas.node.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.maas.node.infrastructure.persistence.po.NodeComponentEventPO;
import org.apache.ibatis.annotations.Mapper;

/** 组件事件 Mapper。 */
@Mapper
public interface NodeComponentEventMapper extends BaseMapper<NodeComponentEventPO> {
}
