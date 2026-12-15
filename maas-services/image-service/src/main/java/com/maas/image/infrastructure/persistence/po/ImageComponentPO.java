/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.infrastructure.persistence.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/** 镜像构件 PO。 */
@TableName("image_component")
public class ImageComponentPO {
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;
    private Long profileId;
    private String name;
    private String version;
    private String type;
    private String license;
    private String purl;
    private String source;
    private String ecosystem;
    private String category;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getProfileId() { return profileId; }
    public void setProfileId(Long profileId) { this.profileId = profileId; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getVersion() { return version; }
    public void setVersion(String version) { this.version = version; }
    public String getType() { return type; }
    public void setType(String type) { this.type = type; }
    public String getLicense() { return license; }
    public void setLicense(String license) { this.license = license; }
    public String getPurl() { return purl; }
    public void setPurl(String purl) { this.purl = purl; }
    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }
    public String getEcosystem() { return ecosystem; }
    public void setEcosystem(String ecosystem) { this.ecosystem = ecosystem; }
    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }
}
