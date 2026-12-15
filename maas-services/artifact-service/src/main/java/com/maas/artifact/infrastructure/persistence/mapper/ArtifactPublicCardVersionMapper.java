package com.maas.artifact.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.maas.artifact.infrastructure.persistence.po.ArtifactPublicCardVersionPO;
import org.apache.ibatis.annotations.Mapper;

/** 公开卡版本 Mapper。 */
@Mapper
public interface ArtifactPublicCardVersionMapper extends BaseMapper<ArtifactPublicCardVersionPO> {
}
