package com.maas.image.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.maas.image.infrastructure.persistence.po.ImageLayerPO;
import org.apache.ibatis.annotations.Mapper;

/** ImageLayer Mapper。 */
@Mapper
public interface ImageLayerMapper extends BaseMapper<ImageLayerPO> {
}
