/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.common.runtime.ws;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;

import java.util.List;
import java.util.Map;

/**
 * WS 各消息的 payload 定义，字段与 docs/protocol/ws-message-schema.json 一一对应。
 */
public final class WsPayloads {

    private WsPayloads() {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Auth(String token) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record AuthAck(boolean ok, Long serverTime, int heartbeatIntervalSeconds, String reason) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record GpuInfo(String gpuType, int gpuCount, int gpuMemMb) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record RunningTask(String taskId, String status, int progress) {
    }

    /** ImageGenWorker 能力（ADR-0019）。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ImageGenCapabilities(String modelFamily, String loadedBaseDigest,
                                       Integer maxResolution, Boolean lora, Boolean controlnet,
                                       Boolean watermark, Boolean nsfw, List<String> schedulers,
                                       Boolean imageConditioning, Integer maxConditionImages,
                                       List<String> conditionRoles, String loadedModelId,
                                       Integer loadedVramMb, Integer peakVramMb,
                                       String loadedAt, String lastUsedAt,
                                       Integer idleTtlSeconds) {

        /** 兼容旧构造：无驻留状态字段。 */
        public ImageGenCapabilities(String modelFamily, String loadedBaseDigest,
                                    Integer maxResolution, Boolean lora, Boolean controlnet,
                                    Boolean watermark, Boolean nsfw, List<String> schedulers,
                                    Boolean imageConditioning, Integer maxConditionImages,
                                    List<String> conditionRoles) {
            this(modelFamily, loadedBaseDigest, maxResolution, lora, controlnet, watermark,
                    nsfw, schedulers, imageConditioning, maxConditionImages, conditionRoles,
                    null, null, null, null, null, null);
        }

        /** 兼容旧构造：无图片条件能力声明。 */
        public ImageGenCapabilities(String modelFamily, String loadedBaseDigest,
                                    Integer maxResolution, Boolean lora, Boolean controlnet,
                                    Boolean watermark, Boolean nsfw, List<String> schedulers) {
            this(modelFamily, loadedBaseDigest, maxResolution, lora, controlnet, watermark,
                    nsfw, schedulers, false, 0, List.of(), null, null, null, null, null, null);
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record RuntimeCapabilities(Boolean sandbox, Map<String, String> tools,
                                      ImageGenCapabilities imageGen, List<String> backends) {

        /** 兼容旧构造（无 backend 能力声明）。 */
        public RuntimeCapabilities(Boolean sandbox, Map<String, String> tools,
                                   ImageGenCapabilities imageGen) {
            this(sandbox, tools, imageGen, List.of());
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record NodeRegister(GpuInfo capabilities, String version, List<RunningTask> runningTasks,
                               RuntimeCapabilities runtimeCapabilities) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record NodeStatus(String status, Double gpuUtil, Long memUsedMb, Double load,
                             List<GpuTaskUsage> tasks) {
    }

    /** GPU 任务级占用（运行时在 NODE_STATUS 中自上报）。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record GpuTaskUsage(String taskId, String runtimeType, Integer gpuIndex,
                               Long vramUsedBytes, String lastActiveAt) {
    }

    /** gpu-agent 注册时的单卡静态信息。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record GpuDeviceInfo(Integer deviceIndex, String vendor, String arch,
                                Long vramTotalBytes, String uuid) {
    }

    /** gpu-agent 上报的容器级占用。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record GpuContainerUsage(String name, List<Long> pids, Long vramUsedBytes,
                                    String taskId, String runtimeType) {
    }

    /** gpu-agent 周期上报的单卡动态指标。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record GpuDeviceReport(Integer deviceIndex, Long vramTotalBytes, Long vramUsedBytes,
                                  Long vramFreeBytes, Integer utilPercent, Integer tempC,
                                  Integer powerW, String state, List<GpuContainerUsage> containers,
                                  String uuid, String vendor, Float memoryUtilization, Float gpuUtilization,
                                  Float temperatureCelsius, Float powerWatts, Float fanSpeedPct,
                                  Integer pcieLinkGen, Integer pcieLinkWidth, Long xidErrorCount,
                                  String health, String healthMessage) {
    }

    /** GPU_REGISTER payload：节点与卡清单。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record GpuRegister(String hostname, String ipAddress, String rocmVersion,
                              List<GpuDeviceInfo> gpus) {
    }

    /** GPU_REPORT payload：卡级动态指标与容器占用（附节点主机名/IP，便于自动发现）。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record GpuReport(String hostname, String ipAddress, List<GpuDeviceReport> gpus, Long seq) {
    }

    /** GPU_KILL_PROCESS（下发给 gpu-agent）：终止指定 GPU 上的进程。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record GpuKillProcess(String commandId, Integer deviceIndex, List<Long> pids, String signal) {
    }

    /** GPU_KILL_RESULT：终止结果。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record GpuKillResult(String commandId, boolean ok, String message) {
    }

    /** GPU_REPORT 确认（回带 seq，agent 借此清理发送缓冲）。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record GpuReportAck(Integer seq) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record TaskAssign(String component, JsonNode spec, int timeoutSeconds) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record TaskAck(boolean accepted, String reason, String leaseToken) {
        public TaskAck(boolean accepted, String reason) {
            this(accepted, reason, null);
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record TaskProgress(String phase, int progress, Long step, Long totalSteps,
                               JsonNode metrics, Long etaSeconds, String leaseToken) {
        public TaskProgress(String phase, int progress, Long step, Long totalSteps,
                            JsonNode metrics, Long etaSeconds) {
            this(phase, progress, step, totalSteps, metrics, etaSeconds, null);
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record TaskSnapshot(Long step, Long totalSteps, String bucket, String key,
                               String checksum, Long sizeBytes) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record TaskLog(String level, String message, Long seq) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record TaskResult(String status, String outputUri, String checksum,
                             Long sizeBytes, JsonNode metrics, Long durationMs, Boolean dryRun,
                             String leaseToken) {
        public TaskResult(String status, String outputUri, String checksum,
                          Long sizeBytes, JsonNode metrics, Long durationMs, Boolean dryRun) {
            this(status, outputUri, checksum, sizeBytes, metrics, durationMs, dryRun, null);
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record TaskError(WsErrorCode code, String message, String detail, boolean retryable,
                            String leaseToken) {
        public TaskError(WsErrorCode code, String message, String detail, boolean retryable) {
            this(code, message, detail, retryable, null);
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record TaskCancel(String reason) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ConfigUpdate(JsonNode params) {
    }

    // ---------------- node-agent（组件编排，M3） ----------------

    /** 统一 GPU 信息（NVIDIA/AMD；vendor 取值 nvidia/amd/ascend）。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record NodeGpuInfo(Integer index, String vendor, String name, String driverVersion,
                              String uuid, Long memoryTotalBytes, Long memoryUsedBytes,
                              Double utilPercent, Double tempC, Double powerW,
                              String rocmVersion, String cudaVersion, Boolean unifiedMemory) {
    }

    /** 节点环境快照。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record NodeEnv(List<NodeGpuInfo> gpus, String driverVersion, String rocmVersion,
                          String cudaVersion, String pythonVersion, String os, String kernel,
                          Integer cpuCores, String cpuModel, Long diskTotalBytes,
                          Long diskFreeBytes, Long memTotalBytes, Long memFreeBytes,
                          String dockerVersion, String arch) {
    }

    /** 组件端口。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ComponentPort(String name, Integer containerPort, Integer hostPort, String protocol) {
    }

    /** 组件资源限制。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ComponentResources(Double cpu, Long memory, Integer gpuCount,
                                     List<Integer> gpuIndexes) {
    }

    /** 组件部署规格。role 为 wire 原样字符串（未知角色不阻断部署/心跳）。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ComponentSpec(String componentId, String role, String name, String image,
                                String tag, Integer replicas, Map<String, String> env,
                                List<ComponentPort> ports, ComponentResources resources,
                                List<String> volumes, String restartPolicy, String logLevel,
                                List<String> command, Boolean privileged) {
    }

    /** 组件实例状态。role 为 wire 原样字符串（未知角色不阻断心跳）。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ComponentStatus(String componentId, String role, String name, String status,
                                  String containerId, String image, String tag,
                                  List<ComponentPort> ports, ComponentResources resources,
                                  String startedAt, String errorMessage, String logLevel) {
    }

    /** NODE_AGENT_REGISTER payload。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record NodeAgentRegister(String hostname, String ipAddress, String agentVersion,
                                    String image, String imageDigest, NodeEnv env,
                                    JsonNode capability,
                                    @JsonDeserialize(using = TolerantComponentStatusListDeserializer.class)
                                    List<ComponentStatus> components) {
    }

    /** NODE_AGENT_HEARTBEAT payload。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record NodeAgentHeartbeat(String ts, Double loadAvg, Long memFreeBytes,
                                     Long diskFreeBytes,
                                     @JsonDeserialize(using = TolerantComponentStatusListDeserializer.class)
                                     List<ComponentStatus> components,
                                     List<Map<String, Object>> metrics) {
    }

    /** COMPONENT_LOG payload（stdout/stderr 增量）。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ComponentLog(String componentId, String stream, Long seq, List<String> lines) {
    }

    /** NODE_CMD payload（管理面下发指令）。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record NodeCmd(String commandId, String command, String componentId, ComponentSpec spec,
                          String image, String tag, String level, Integer tail, JsonNode query,
                          Integer timeoutSeconds) {
    }

    /** NODE_CMD_ACK payload。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record NodeCmdAck(String commandId, boolean accepted, String reason) {
    }

    /** NODE_CMD_RESULT payload。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record NodeCmdResult(String commandId, String componentId, String command, boolean ok,
                                String message, ComponentStatus component, List<String> logLines,
                                Integer total) {
    }
}
