package com.maas.image.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.maas.image.infrastructure.persistence.po.ImageArtifactPO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;
import java.util.Map;

/** 镜像产物 Mapper。 */
@Mapper
public interface ImageArtifactMapper extends BaseMapper<ImageArtifactPO> {

    /** 更新处置（M2-a）。 */
    @Update("UPDATE image.image_artifact SET disposition=#{disposition}, critical_count=#{critical}, "
            + "high_count=#{high}, medium_count=#{medium}, low_count=#{low}, scan_status=#{scanStatus}, "
            + "disposed_at=#{at} WHERE id=#{id} AND deleted=0")
    int updateDisposition(@Param("id") Long id, @Param("disposition") String disposition,
                          @Param("critical") int critical, @Param("high") int high,
                          @Param("medium") int medium, @Param("low") int low,
                          @Param("scanStatus") String scanStatus, @Param("at") java.time.OffsetDateTime at);

    /** 更新豁免（M2-a）。 */
    @Update("UPDATE image.image_artifact SET waived=#{waived}, waiver_reason=#{reason}, waived_by=#{by}, "
            + "waived_at=#{at} WHERE id=#{id} AND deleted=0")
    int updateWaiver(@Param("id") Long id, @Param("waived") boolean waived, @Param("reason") String reason,
                     @Param("by") String by, @Param("at") java.time.OffsetDateTime at);

    /** 处置行（治理查询/展示）。 */
    @Select("SELECT id, repository, tag, digest, disposition, critical_count AS critical, high_count AS high, "
            + "medium_count AS medium, low_count AS low, scan_status AS scanStatus, waived, waiver_reason AS waiverReason, "
            + "waived_by AS waivedBy, waived_at AS waivedAt, disposed_at AS disposedAt "
            + "FROM image.image_artifact WHERE id=#{id} AND deleted=0")
    Map<String, Object> dispositionRow(@Param("id") Long id);

    /** 被阻断且未豁免的产物（治理清单）。 */
    @Select("SELECT id, repository, tag, digest, disposition, critical_count AS critical, high_count AS high, "
            + "medium_count AS medium, low_count AS low, disposed_at AS disposedAt "
            + "FROM image.image_artifact WHERE deleted=0 AND waived=FALSE "
            + "AND disposition IN ('block','quarantine') ORDER BY disposed_at DESC LIMIT 200")
    List<Map<String, Object>> blockedArtifacts();
}

