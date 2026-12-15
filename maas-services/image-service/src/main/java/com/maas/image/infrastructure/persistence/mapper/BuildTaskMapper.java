package com.maas.image.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.maas.image.infrastructure.persistence.po.BuildTaskPO;
import org.apache.ibatis.annotations.Mapper;

/** 构建任务 Mapper。 */
@Mapper
public interface BuildTaskMapper extends BaseMapper<BuildTaskPO> {
}
