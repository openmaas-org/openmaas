/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.domain.port;

import java.util.List;
import java.util.Optional;

/**
 * ImageGenWorker 能力与槽位目录（ADR-0019）。
 *
 * <p>分层：domain port。app 通过本端口选择 worker，不依赖 WS adapter。</p>
 */
public interface ImageGenWorkerCatalog {

    /**
     * 获取一个满足任务要求且未被占用的 worker，并预留槽位。
     *
     * @param tenantId    租户 ID（0=平台共享 worker）
     * @param width       图片宽度
     * @param height      图片高度
     * @param needsLora   是否需要 LoRA
     * @param scheduler   采样器（空=不限制）
     * @return worker；无可用时 empty
     */
    default Optional<Worker> acquire(long tenantId, int width, int height, boolean needsLora,
                                     String scheduler) {
        return acquire(tenantId, width, height, needsLora, scheduler, false, null);
    }

    /**
     * 获取 worker，并优先选择已加载相同 base digest 的节点。
     *
     * @param tenantId            租户 ID
     * @param width               图片宽度
     * @param height              图片高度
     * @param needsLora           是否需要 LoRA
     * @param scheduler           采样器
     * @param preferredBaseDigest 期望复用的已加载 base digest（可空）
     * @return worker；无可用时 empty
     */
    default Optional<Worker> acquire(long tenantId, int width, int height, boolean needsLora,
                                     String scheduler, String preferredBaseDigest) {
        return acquire(tenantId, width, height, needsLora, scheduler, false,
                preferredBaseDigest);
    }

    /**
     * 获取满足任务要求（含生成参考图能力）的 worker。
     *
     * @param tenantId            租户 ID
     * @param width               图片宽度
     * @param height              图片高度
     * @param needsLora           是否需要 LoRA
     * @param scheduler           采样器
     * @param needsCondition      是否需要 imageConditioning
     * @param preferredBaseDigest 期望复用的已加载 base digest（可空）
     * @return worker；无可用时 empty
     */
    Optional<Worker> acquire(long tenantId, int width, int height, boolean needsLora,
                             String scheduler, boolean needsCondition,
                             String preferredBaseDigest);

    /** 释放 worker 预留槽位。 */
    void release(String nodeId);

    /** 心跳续期槽位预留；serving 重启后可用在途任务心跳恢复 busy。 */
    void heartbeat(String nodeId);

    /** 查询当前租户可见的 worker 槽位。 */
    List<Slot> list(long tenantId);

    /** 是否存在在线且已注册 ImageGen 能力的 worker（不考虑占用）。 */
    boolean hasOnlineWorkers(long tenantId);

    /**
     * 是否存在能力匹配的在线 worker（不考虑槽位占用）。
     *
     * <p>用于区分“无 worker”与“有 worker 但参数不支持”，后者应快速失败。</p>
     */
    default boolean hasCompatibleWorker(long tenantId, int width, int height, boolean needsLora,
                                        String scheduler) {
        return hasCompatibleWorker(tenantId, width, height, needsLora, scheduler, false);
    }

    /** 是否存在能力匹配（含条件图能力）的在线 worker。 */
    boolean hasCompatibleWorker(long tenantId, int width, int height, boolean needsLora,
                                String scheduler, boolean needsCondition);

    /** 单个 worker 能力。 */
    record Worker(String nodeId, String bootId, int maxResolution, boolean lora,
                  List<String> schedulers, String loadedBaseDigest,
                  boolean imageConditioning) {

        /** 兼容旧构造：未上报 bootId/条件图能力。 */
        public Worker(String nodeId, int maxResolution, boolean lora, List<String> schedulers,
                      String loadedBaseDigest) {
            this(nodeId, null, maxResolution, lora, schedulers, loadedBaseDigest, false);
        }

        /** 兼容旧构造：未上报条件图能力。 */
        public Worker(String nodeId, int maxResolution, boolean lora, List<String> schedulers,
                      String loadedBaseDigest, boolean imageConditioning) {
            this(nodeId, null, maxResolution, lora, schedulers, loadedBaseDigest,
                    imageConditioning);
        }
    }

    /** 队列状态展示用槽位（含当前驻留状态）。 */
    record Slot(String nodeId, boolean busy, int maxResolution, String loadedBaseDigest,
                boolean imageConditioning, String loadedModelId, Integer loadedVramMb,
                Integer peakVramMb, String loadedAt, String lastUsedAt,
                Integer idleTtlSeconds) {

        /** 兼容旧构造：无驻留状态字段。 */
        public Slot(String nodeId, boolean busy, int maxResolution, String loadedBaseDigest,
                    boolean imageConditioning) {
            this(nodeId, busy, maxResolution, loadedBaseDigest, imageConditioning,
                    null, null, null, null, null, null);
        }

        /** 兼容旧构造：未上报条件图能力时视为不支持。 */
        public Slot(String nodeId, boolean busy, int maxResolution, String loadedBaseDigest) {
            this(nodeId, busy, maxResolution, loadedBaseDigest, false);
        }
    }
}
