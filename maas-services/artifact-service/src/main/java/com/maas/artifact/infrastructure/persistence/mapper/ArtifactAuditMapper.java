package com.maas.artifact.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.maas.artifact.infrastructure.persistence.po.ArtifactAuditPO;
import org.apache.ibatis.annotations.Mapper;

/** 制品审计 Mapper。 */
@Mapper
public interface ArtifactAuditMapper extends BaseMapper<ArtifactAuditPO> {
}
