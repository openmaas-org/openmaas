package com.maas.basemodel.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.maas.basemodel.infrastructure.persistence.po.ModelAssetScanTaskPO;
import org.apache.ibatis.annotations.Mapper;

/** 基模收尾扫描任务 Mapper。 */
@Mapper
public interface ModelAssetScanTaskMapper extends BaseMapper<ModelAssetScanTaskPO> {
}
