package com.maas.artifact.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.maas.artifact.infrastructure.persistence.po.ArtifactPublicationPO;
import org.apache.ibatis.annotations.Mapper;

/** 公开发布快照 Mapper。 */
@Mapper
public interface ArtifactPublicationMapper extends BaseMapper<ArtifactPublicationPO> {
}
