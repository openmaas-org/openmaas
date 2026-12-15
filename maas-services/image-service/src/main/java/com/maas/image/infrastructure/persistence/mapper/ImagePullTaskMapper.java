package com.maas.image.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.maas.image.infrastructure.persistence.po.ImagePullTaskPO;
import java.util.Collection;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 基础镜像拉取任务 Mapper。 */
@Mapper
public interface ImagePullTaskMapper extends BaseMapper<ImagePullTaskPO> {

    /** 物理删除已结束任务（绕过逻辑删除）。 */
    @Delete("DELETE FROM image_pull_task WHERE status IN ('succeeded','failed','cancelled')")
    int deleteFinishedPhysical();

    /** 物理删除指定已结束任务。 */
    @Delete("<script>DELETE FROM image_pull_task WHERE status IN ('succeeded','failed','cancelled') "
            + "AND id IN <foreach collection='ids' item='i' open='(' separator=',' close=')'>#{i}</foreach></script>")
    int deleteByIdsPhysical(@Param("ids") Collection<Long> ids);
}
