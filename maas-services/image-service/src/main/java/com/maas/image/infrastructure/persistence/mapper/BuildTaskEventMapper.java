package com.maas.image.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.maas.image.infrastructure.persistence.po.BuildTaskEventPO;
import org.apache.ibatis.annotations.Mapper;

/** 构建事件 Mapper。 */
@Mapper
public interface BuildTaskEventMapper extends BaseMapper<BuildTaskEventPO> {
}
