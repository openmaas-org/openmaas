package com.maas.image.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.maas.image.infrastructure.persistence.po.ImageSpecPO;
import org.apache.ibatis.annotations.Mapper;

/** 镜像规约 Mapper。 */
@Mapper
public interface ImageSpecMapper extends BaseMapper<ImageSpecPO> {
}
