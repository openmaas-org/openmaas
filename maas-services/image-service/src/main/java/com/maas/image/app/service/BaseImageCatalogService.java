/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.service;

import com.maas.image.app.port.BaseImageCatalog;
import com.maas.image.domain.vo.BaseImageCatalogItem;
import org.springframework.stereotype.Service;

import java.util.List;

/** 基础镜像目录查询。分层：app/service。 */
@Service
public class BaseImageCatalogService {

    private final BaseImageCatalog catalog;

    public BaseImageCatalogService(BaseImageCatalog catalog) {
        this.catalog = catalog;
    }

    /** 全部目录项。 */
    public List<BaseImageCatalogItem> list() {
        return catalog.list();
    }
}
