/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.infrastructure.persistence.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/** 镜像分层 PO。 */
@TableName("image_layer")
public class ImageLayerPO {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long profileId;
    private Integer seq;
    private String digest;
    private Long sizeBytes;
    private String mediaType;
    private String createdBy;
    private Integer emptyLayer;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getProfileId() { return profileId; }
    public void setProfileId(Long profileId) { this.profileId = profileId; }
    public Integer getSeq() { return seq; }
    public void setSeq(Integer seq) { this.seq = seq; }
    public String getDigest() { return digest; }
    public void setDigest(String digest) { this.digest = digest; }
    public Long getSizeBytes() { return sizeBytes; }
    public void setSizeBytes(Long sizeBytes) { this.sizeBytes = sizeBytes; }
    public String getMediaType() { return mediaType; }
    public void setMediaType(String mediaType) { this.mediaType = mediaType; }
    public String getCreatedBy() { return createdBy; }
    public void setCreatedBy(String createdBy) { this.createdBy = createdBy; }
    public Integer getEmptyLayer() { return emptyLayer; }
    public void setEmptyLayer(Integer emptyLayer) { this.emptyLayer = emptyLayer; }
}
