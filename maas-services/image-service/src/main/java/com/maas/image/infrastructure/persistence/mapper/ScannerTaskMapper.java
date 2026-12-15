package com.maas.image.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.maas.image.infrastructure.persistence.po.ScannerTaskPO;
import org.apache.ibatis.annotations.Mapper;

/** 镜像内容扫描任务 Mapper。 */
@Mapper
public interface ScannerTaskMapper extends BaseMapper<ScannerTaskPO> {
}
