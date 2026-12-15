package com.maas.image.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.maas.image.infrastructure.persistence.po.ImageFeaturePO;
import org.apache.ibatis.annotations.Mapper;

/** 镜像特征 Mapper。 */
@Mapper
public interface ImageFeatureMapper extends BaseMapper<ImageFeaturePO> {
}
