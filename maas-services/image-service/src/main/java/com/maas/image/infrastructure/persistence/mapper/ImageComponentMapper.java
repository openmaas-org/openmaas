package com.maas.image.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.maas.image.infrastructure.persistence.po.ImageComponentPO;
import org.apache.ibatis.annotations.Mapper;

/** ImageComponent Mapper。 */
@Mapper
public interface ImageComponentMapper extends BaseMapper<ImageComponentPO> {
}
