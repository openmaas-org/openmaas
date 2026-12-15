package com.maas.image.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.maas.image.infrastructure.persistence.po.ImageProfilePO;
import org.apache.ibatis.annotations.Mapper;

/** ImageProfile Mapper。 */
@Mapper
public interface ImageProfileMapper extends BaseMapper<ImageProfilePO> {
}
