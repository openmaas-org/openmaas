/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.port;

import com.maas.image.domain.vo.BaseImageCatalogItem;

import java.util.List;
import java.util.Optional;

/** 基础镜像目录（domain/app 端口）。 */
public interface BaseImageCatalog {

    /** 全部目录项。 */
    List<BaseImageCatalogItem> list();

    /** 按名称查找。 */
    Optional<BaseImageCatalogItem> findByName(String name);
}
