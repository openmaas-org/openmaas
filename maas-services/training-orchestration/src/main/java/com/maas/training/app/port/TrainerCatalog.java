/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.app.port;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.List;

/** 训练配方清单目录（读取 trainers.yaml）。分层：app/port。 */
public interface TrainerCatalog {

    /**
     * 全部配方条目。
     *
     * @return 配方 JsonNode 列表；未加载为空
     */
    List<JsonNode> trainers();

    /**
     * 运行时镜像声明（trainers.yaml 顶层 runtime_images）。
     *
     * @return 运行时镜像节点；缺失为空节点
     */
    default JsonNode runtimeImages() {
        return com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.objectNode();
    }
}
