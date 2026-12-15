package com.maas.image.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.maas.image.infrastructure.persistence.po.BaseImagePO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.Map;

/** BaseImage Mapper。 */
@Mapper
public interface BaseImageMapper extends BaseMapper<BaseImagePO> {

    /** 更新处置（M2-a）。 */
    @Update("UPDATE image.base_image SET disposition=#{disposition}, critical_count=#{critical}, "
            + "high_count=#{high}, medium_count=#{medium}, low_count=#{low}, scan_status=#{scanStatus}, "
            + "disposed_at=#{at}, updated_at=now() WHERE id=#{id}")
    int updateDisposition(@Param("id") Long id, @Param("disposition") String disposition,
                          @Param("critical") int critical, @Param("high") int high,
                          @Param("medium") int medium, @Param("low") int low,
                          @Param("scanStatus") String scanStatus, @Param("at") java.time.OffsetDateTime at);

    /** 更新豁免（M2-a）。 */
    @Update("UPDATE image.base_image SET waived=#{waived}, waiver_reason=#{reason}, waived_by=#{by}, "
            + "waived_at=#{at}, updated_at=now() WHERE id=#{id}")
    int updateWaiver(@Param("id") Long id, @Param("waived") boolean waived, @Param("reason") String reason,
                     @Param("by") String by, @Param("at") java.time.OffsetDateTime at);

    /** 处置行（展示/治理查询）。 */
    @Select("SELECT id, repository, tag, digest, disposition, critical_count AS critical, high_count AS high, "
            + "medium_count AS medium, low_count AS low, scan_status AS scanStatus, waived, "
            + "waiver_reason AS waiverReason, waived_by AS waivedBy, waived_at AS waivedAt, disposed_at AS disposedAt "
            + "FROM image.base_image WHERE id=#{id}")
    Map<String, Object> dispositionRow(@Param("id") Long id);

    /** 指定仓库+tag 是否本地可用（依赖就绪判定）。 */
    @Select("SELECT count(*) > 0 FROM image.base_image WHERE repository=#{repository} AND tag=#{tag} "
            + "AND local_available=1")
    boolean isLocalAvailable(@Param("repository") String repository, @Param("tag") String tag);

    /** 按仓库取最新处置（构建闸门）。 */
    @Select("SELECT disposition, waived FROM image.base_image WHERE repository=#{repository} "
            + "ORDER BY id DESC LIMIT 1")
    Map<String, Object> dispositionByRepository(@Param("repository") String repository);
}

