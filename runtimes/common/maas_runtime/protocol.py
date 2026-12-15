# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""WS 控制面协议模型 —— 与 docs/protocol/ws-message-schema.json 一一对应。

字段名刻意保持 camelCase 以匹配 wire 格式。Java 侧对应实现：
maas-common/common-runtime-ws。
"""

from __future__ import annotations

from enum import Enum
from typing import Any, Literal, Optional

from pydantic import BaseModel, ConfigDict, Field, model_validator


class RuntimeType(str, Enum):
    MODEL_PULLER = "model-puller"
    MODEL_COMPRESSOR = "model-compressor"
    MODEL_TRAINER = "model-trainer"
    OLLAMA_WORKER = "model-ollama-worker"
    IMAGEGEN_WORKER = "imagegen-worker"
    DATASET_IMPORTER = "dataset-importer"
    GPU_AGENT = "gpu-agent"
    NODE_AGENT = "node-agent"
    IMAGE_BUILDER = "image-builder"
    BUILDKIT = "buildkit"
    IMAGE_SCANNER = "image-scanner"
    MODEL_SCANNER = "model-scanner"
    DATASET_SCANNER = "dataset-scanner"
    DATASET_TRANSFORMER = "dataset-transformer"
    DATASET_INDEXER = "dataset-indexer"
    INFERENCE_WORKER = "inference-worker"
    MODEL_INFERENCE_WORKER = "model-inference-worker"
    SECURITY_CLAMD = "security-clamd"
    MODEL_PROVENANCE = "model-provenance"
    UNKNOWN = "unknown"

    @classmethod
    def _missing_(cls, value: object) -> "RuntimeType | None":
        """旧 wire 名兼容（过渡；后续版本移除）。"""
        if not isinstance(value, str):
            return None
        return {
            "scanner": cls.IMAGE_SCANNER,
            "clamd": cls.SECURITY_CLAMD,
            "provenance": cls.MODEL_PROVENANCE,
            "ollama-worker": cls.OLLAMA_WORKER,
        }.get(value, cls.UNKNOWN)


class MessageType(str, Enum):
    AUTH = "AUTH"
    AUTH_ACK = "AUTH_ACK"
    NODE_REGISTER = "NODE_REGISTER"
    NODE_STATUS = "NODE_STATUS"
    PING = "PING"
    PONG = "PONG"
    TASK_ASSIGN = "TASK_ASSIGN"
    TASK_ACK = "TASK_ACK"
    TASK_PROGRESS = "TASK_PROGRESS"
    TASK_SNAPSHOT = "TASK_SNAPSHOT"
    TASK_LOG = "TASK_LOG"
    TASK_RESULT = "TASK_RESULT"
    TASK_ERROR = "TASK_ERROR"
    TASK_CANCEL = "TASK_CANCEL"
    CONFIG_UPDATE = "CONFIG_UPDATE"
    GPU_REGISTER = "GPU_REGISTER"
    GPU_REPORT = "GPU_REPORT"
    GPU_REPORT_ACK = "GPU_REPORT_ACK"
    GPU_KILL_PROCESS = "GPU_KILL_PROCESS"
    GPU_KILL_RESULT = "GPU_KILL_RESULT"
    NODE_AGENT_REGISTER = "NODE_AGENT_REGISTER"
    NODE_AGENT_HEARTBEAT = "NODE_AGENT_HEARTBEAT"
    COMPONENT_STATUS = "COMPONENT_STATUS"
    COMPONENT_LOG = "COMPONENT_LOG"
    NODE_CMD = "NODE_CMD"
    NODE_CMD_ACK = "NODE_CMD_ACK"
    NODE_CMD_RESULT = "NODE_CMD_RESULT"


class ErrorCode(int, Enum):
    OK = 1000
    AUTH_FAILED = 4001
    TOKEN_EXPIRED = 4002
    RUNTIME_TYPE_MISMATCH = 4003
    NODE_ALREADY_CONNECTED = 4004
    INVALID_PAYLOAD = 4100
    TASK_NOT_FOUND = 4101
    TASK_ALREADY_RUNNING = 4102
    TASK_CANCELLED = 4103
    GPU_OOM = 4200
    GPU_UNAVAILABLE = 4201
    MEMORY_INSUFFICIENT = 4202
    MODEL_DOWNLOAD_FAILED = 4300
    MODEL_FORMAT_UNSUPPORTED = 4301
    CHECKSUM_MISMATCH = 4302
    TRAINING_FAILED = 4400
    DATASET_INVALID = 4401
    TRAINING_ENV_UNSUPPORTED = 4402
    INFERENCE_LOAD_FAILED = 4500
    IMAGE_NSFW_BLOCKED = 4501
    INTERNAL_ERROR = 5000

    @property
    def retryable(self) -> bool:
        return self in _RETRYABLE


_RETRYABLE = {
    ErrorCode.GPU_OOM,
    ErrorCode.GPU_UNAVAILABLE,
    ErrorCode.MEMORY_INSUFFICIENT,
    ErrorCode.MODEL_DOWNLOAD_FAILED,
    ErrorCode.CHECKSUM_MISMATCH,
    ErrorCode.TRAINING_FAILED,
    ErrorCode.INFERENCE_LOAD_FAILED,
    ErrorCode.INTERNAL_ERROR,
}


class ErrorInfo(BaseModel):
    model_config = ConfigDict(extra="ignore")  # 容忍控制面新增字段（前向兼容）

    code: ErrorCode
    message: str
    detail: Optional[str] = None
    retryable: bool
    leaseToken: Optional[str] = None


class GpuInfo(BaseModel):
    model_config = ConfigDict(extra="ignore")  # 容忍控制面新增字段（前向兼容）

    gpuType: str
    gpuCount: int = Field(ge=0)
    gpuMemMb: int = Field(ge=0)


class ImageGenCapabilities(BaseModel):
    """ImageGenWorker 能力（ADR-0019），供 serving-service 做能力路由。"""

    model_config = ConfigDict(extra="ignore")  # 容忍控制面新增字段（前向兼容）

    modelFamily: str = "sdxl"
    loadedBaseDigest: Optional[str] = None
    maxResolution: int = Field(default=1024, ge=512, le=2048)
    lora: bool = True
    controlnet: bool = False
    watermark: bool = False
    nsfw: bool = False
    schedulers: list[str] = Field(default_factory=lambda: ["euler"])
    imageConditioning: bool = False
    maxConditionImages: int = Field(default=0, ge=0, le=8)
    conditionRoles: list[str] = Field(default_factory=list)
    loadedModelId: Optional[str] = None
    loadedVramMb: Optional[int] = None
    peakVramMb: Optional[int] = None
    loadedAt: Optional[str] = None
    lastUsedAt: Optional[str] = None
    idleTtlSeconds: Optional[int] = None


class RuntimeCapabilities(BaseModel):
    """运行时能力（沙箱/扫描工具版本），用于后端调度与降级标注。"""

    model_config = ConfigDict(extra="ignore")  # 容忍控制面新增字段（前向兼容）

    sandbox: bool = False
    tools: dict[str, str] = Field(default_factory=dict)
    imageGen: Optional[ImageGenCapabilities] = None
    backends: list[str] = Field(default_factory=list)


class RunningTask(BaseModel):
    model_config = ConfigDict(extra="ignore")  # 容忍控制面新增字段（前向兼容）

    taskId: str
    status: str
    progress: int = Field(ge=0, le=100)


class ImageGenPostprocess(BaseModel):
    """图像后处理开关（首版未实现时仍显式回传）。"""
    model_config = ConfigDict(extra="ignore")  # 容忍控制面新增字段（前向兼容）
    watermark: bool = False
    nsfw: bool = False


class WsPayloads:
    """payload 模型集合，命名与 Java WsPayloads 对应。"""

    class Auth(BaseModel):
        model_config = ConfigDict(extra="ignore")  # 容忍控制面新增字段（前向兼容）
        token: str = Field(min_length=1)

    class AuthAck(BaseModel):
        model_config = ConfigDict(extra="ignore")  # 容忍控制面新增字段（前向兼容）
        ok: bool
        serverTime: Optional[int] = Field(default=None, ge=0)
        heartbeatIntervalSeconds: int = Field(ge=1)
        reason: Optional[str] = None
        protocolVersion: Optional[int] = None
        supportedRuntimeTypes: Optional[list[str]] = None

    class NodeRegister(BaseModel):
        model_config = ConfigDict(extra="ignore")  # 容忍控制面新增字段（前向兼容）
        capabilities: GpuInfo
        version: Optional[str] = None
        bootId: Optional[str] = None
        runningTasks: list[RunningTask]
        runtimeCapabilities: Optional[RuntimeCapabilities] = None

    class GpuTaskUsage(BaseModel):
        model_config = ConfigDict(extra="ignore")  # 容忍控制面新增字段（前向兼容）
        taskId: str
        runtimeType: RuntimeType
        gpuIndex: int = Field(ge=0)
        vramUsedBytes: Optional[int] = None
        lastActiveAt: Optional[str] = None

    class GpuDeviceInfo(BaseModel):
        model_config = ConfigDict(extra="ignore")  # 容忍控制面新增字段（前向兼容）
        deviceIndex: int = Field(ge=0)
        vendor: str
        arch: Optional[str] = None
        vramTotalBytes: int = Field(ge=0)
        uuid: Optional[str] = None

    class GpuContainerUsage(BaseModel):
        model_config = ConfigDict(extra="ignore")  # 容忍控制面新增字段（前向兼容）
        name: str
        pids: list[int] = Field(default_factory=list)
        vramUsedBytes: Optional[int] = None
        taskId: Optional[str] = None
        runtimeType: Optional[str] = None

    class GpuDeviceReport(BaseModel):
        model_config = ConfigDict(extra="ignore")  # 容忍控制面新增字段（前向兼容）
        deviceIndex: int = Field(ge=0)
        vramTotalBytes: int = Field(ge=0)
        vramUsedBytes: int = Field(ge=0)
        vramFreeBytes: int = Field(ge=0)
        utilPercent: Optional[int] = None
        tempC: Optional[int] = None
        powerW: Optional[int] = None
        state: Optional[str] = None
        containers: list[GpuContainerUsage] = Field(default_factory=list)
        # ---- 增量（可选，向后兼容）----
        uuid: Optional[str] = None
        vendor: Optional[str] = None
        memoryUtilization: Optional[float] = None
        gpuUtilization: Optional[float] = None
        temperatureCelsius: Optional[float] = None
        powerWatts: Optional[float] = None
        fanSpeedPct: Optional[float] = None
        pcieLinkGen: Optional[int] = None
        pcieLinkWidth: Optional[int] = None
        xidErrorCount: Optional[int] = None
        health: Optional[str] = None
        healthMessage: Optional[str] = None

    class GpuRegister(BaseModel):
        model_config = ConfigDict(extra="ignore")  # 容忍控制面新增字段（前向兼容）
        hostname: str
        ipAddress: Optional[str] = None
        rocmVersion: Optional[str] = None
        gpus: list[GpuDeviceInfo]

    class GpuReport(BaseModel):
        model_config = ConfigDict(extra="ignore")  # 容忍控制面新增字段（前向兼容）
        hostname: Optional[str] = None
        ipAddress: Optional[str] = None
        gpus: list[GpuDeviceReport]
        seq: Optional[int] = None

    class GpuReportAck(BaseModel):
        model_config = ConfigDict(extra="ignore")  # 容忍控制面新增字段（前向兼容）
        seq: int

    class GpuKillProcess(BaseModel):
        model_config = ConfigDict(extra="ignore")  # 容忍控制面新增字段（前向兼容）
        commandId: Optional[str] = None
        deviceIndex: Optional[int] = None
        pids: list[int] = Field(default_factory=list)
        signal: Optional[str] = None

    class GpuKillResult(BaseModel):
        model_config = ConfigDict(extra="ignore")  # 容忍控制面新增字段（前向兼容）
        commandId: Optional[str] = None
        ok: bool
        message: Optional[str] = None

    class NodeStatus(BaseModel):
        model_config = ConfigDict(extra="ignore")  # 容忍控制面新增字段（前向兼容）
        status: str
        gpuUtil: Optional[float] = None
        memUsedMb: Optional[int] = None
        load: Optional[float] = None
        tasks: list[GpuTaskUsage] = Field(default_factory=list)

    class TaskAssign(BaseModel):
        model_config = ConfigDict(extra="ignore")  # 容忍控制面新增字段（前向兼容）
        component: RuntimeType
        spec: dict[str, Any]
        timeoutSeconds: int = Field(ge=1)
        leaseToken: Optional[str] = None

    class PullSpec(BaseModel):
        model_config = ConfigDict(extra="ignore")  # 容忍控制面新增字段（前向兼容）
        source: Literal["hf", "modelscope", "http", "local", "sftp"]
        repoId: str
        revision: Optional[str] = None
        files: Optional[list[str]] = None
        targetUri: str
        secretRef: Optional[str] = None
        excludePatterns: Optional[list[str]] = None
        endpoint: Optional[str] = None

    class AssetScanSpec(BaseModel):
        """基模收尾扫描任务规格（Phase 0 骨架）。"""
        model_config = ConfigDict(extra="ignore")  # 容忍控制面新增字段（前向兼容）
        baseModelId: int
        revision: str
        storagePrefix: str            # s3://bucket/prefix/
        subPath: Optional[str] = None # 相对子路径（多变体时）

    class DatasetScanSpec(BaseModel):
        """数据集收尾扫描任务规格（Phase 1）。"""
        model_config = ConfigDict(extra="ignore")  # 容忍控制面新增字段（前向兼容）
        datasetId: int
        version: int = 1
        storagePrefix: str                 # s3://bucket/prefix/
        files: Optional[list[str]] = None  # 相对路径过滤（空=全部）
        options: Optional[dict[str, Any]] = None

    class DatasetTransformSpec(BaseModel):
        """数据集派生处理任务规格（Phase 3）。"""
        model_config = ConfigDict(extra="ignore")  # 容忍控制面新增字段（前向兼容）
        datasetId: int
        version: int = 1
        storagePrefix: str                  # 源 s3://bucket/prefix/
        outputPrefix: str                   # 派生 s3://bucket/prefix/
        operations: list[dict[str, Any]]    # [{type: decompress|normalize|convert|dedup|pii|split, ...}]
        options: Optional[dict[str, Any]] = None

    class DatasetIndexSpec(BaseModel):
        """数据集检索索引构建任务规格（Phase 4：倒排索引）。"""
        model_config = ConfigDict(extra="ignore")  # 容忍控制面新增字段（前向兼容）
        datasetId: int
        version: int = 1
        storagePrefix: str                  # 源 s3://bucket/prefix/
        outputPrefix: str                   # 索引输出 s3://bucket/prefix/
        options: Optional[dict[str, Any]] = None   # {textFields: [...]}

    class CompressSpec(BaseModel):
        model_config = ConfigDict(extra="ignore")  # 容忍控制面新增字段（前向兼容）
        sourceUri: str
        method: Literal["awq", "gptq", "prune", "distill", "gguf"]
        targetQuant: Optional[Literal["int4", "int8", "fp16", "q4_k_m"]] = None
        calibrationUri: Optional[str] = None
        outputUri: str
        sourceSizeBytes: Optional[int] = Field(default=None, ge=0)
        config: Optional[dict[str, Any]] = None

    class TrainSpec(BaseModel):
        model_config = ConfigDict(extra="ignore")  # 容忍控制面新增字段（前向兼容）
        baseModelUri: str
        datasetUri: str
        validationUri: Optional[str] = None
        testUri: Optional[str] = None
        method: Literal["sft", "lora", "qlora", "full", "dpo", "orpo", "pretrain", "eval",
                        "awq", "gptq", "gguf", "distillation", "grpo", "ppo"]
        hyperparams: Optional[dict[str, Any]] = None
        outputUri: str
        resumeFrom: Optional[str] = None
        tensorParallel: Optional[int] = None
        gpuCount: Optional[int] = None
        backend: Optional[Literal["auto", "gpu", "cpu", "dry-run"]] = None
        precision: Optional[Literal["bf16", "fp16", "fp32"]] = None

    class ImageGenTaskSpec(BaseModel):
        """ImageGenWorker TASK_ASSIGN 规格（ADR-0019）。"""
        model_config = ConfigDict(extra="ignore")  # 容忍控制面新增字段（前向兼容）

        modelId: str = Field(min_length=1, max_length=128)
        baseModelUri: str = Field(min_length=1)
        baseDigest: str = Field(min_length=1, max_length=128)
        adapterUri: Optional[str] = None
        adapterDigest: Optional[str] = Field(default=None, max_length=128)
        conditionUri: Optional[str] = None
        conditionDigest: Optional[str] = Field(default=None, max_length=128)
        conditionRole: Optional[str] = Field(default="subject", max_length=16)
        prompt: str = Field(min_length=1, max_length=4000)
        negativePrompt: Optional[str] = Field(default=None, max_length=4000)
        width: int = Field(default=1024, ge=512, le=2048)
        height: int = Field(default=1024, ge=512, le=2048)
        steps: int = Field(default=30, ge=1, le=100)
        cfg: float = Field(default=7.0, ge=1.0, le=20.0)
        seed: Optional[int] = None
        scheduler: str = Field(default="euler", max_length=32)
        snapshotEnabled: bool = False
        snapshotIntervalSteps: Optional[int] = Field(default=None, ge=1, le=50)
        snapshotMaxCount: Optional[int] = Field(default=12, ge=1, le=30)
        outputBucket: str = Field(default="maas-models", min_length=1, max_length=63)
        outputPrefix: str = Field(default="", max_length=512)
        postprocess: ImageGenPostprocess = Field(default_factory=ImageGenPostprocess)

        @model_validator(mode="after")
        def _check_adapter_pair(self) -> "WsPayloads.ImageGenTaskSpec":
            """adapterUri/adapterDigest 必须成对出现。"""
            if bool(self.adapterUri) != bool(self.adapterDigest):
                raise ValueError("adapterUri and adapterDigest must be provided together")
            return self

    class ServeSpec(BaseModel):
        model_config = ConfigDict(extra="ignore")  # 容忍控制面新增字段（前向兼容）
        endpointId: Optional[str] = None
        modelUri: str
        baseModelUri: Optional[str] = None
        engine: Literal["vllm", "tgi", "ollama", "transformers", "llama-cpp"]
        backend: Optional[Literal["vllm", "transformers", "ollama", "tgi", "llama-cpp"]] = None
        precision: Optional[Literal["bf16", "fp16", "fp32"]] = None
        device: Optional[str] = None
        tensorParallel: Optional[int] = None
        maxModelLen: Optional[int] = None
        gpuMemoryUtil: Optional[float] = None
        gpuMemoryMb: Optional[int] = None
        port: int = Field(ge=1, le=65535)
        replicas: Optional[int] = None
        adapterUri: Optional[str] = None
        modelChecksum: Optional[str] = None
        adapterChecksum: Optional[str] = None
        loraUri: Optional[str] = None
        loraName: Optional[str] = None
        maxLoras: Optional[int] = None
        maxLoraRank: Optional[int] = None
        dryRun: Optional[bool] = None
        idleTtlSeconds: Optional[float] = None

    class TaskAck(BaseModel):
        model_config = ConfigDict(extra="ignore")  # 容忍控制面新增字段（前向兼容）
        accepted: bool
        reason: Optional[str] = None
        leaseToken: Optional[str] = None

    class TaskProgress(BaseModel):
        model_config = ConfigDict(extra="ignore")  # 容忍控制面新增字段（前向兼容）
        phase: str
        progress: int = Field(ge=0, le=100)
        step: Optional[int] = None
        totalSteps: Optional[int] = None
        metrics: Optional[dict[str, Any]] = None
        etaSeconds: Optional[int] = None
        leaseToken: Optional[str] = None

    class TaskSnapshot(BaseModel):
        model_config = ConfigDict(extra="ignore")  # 容忍控制面新增字段（前向兼容）
        step: int = Field(ge=1)
        totalSteps: int = Field(ge=1)
        bucket: str = Field(min_length=1, max_length=128)
        key: str = Field(min_length=1, max_length=512)
        checksum: Optional[str] = None
        sizeBytes: Optional[int] = None

    class TaskLog(BaseModel):
        model_config = ConfigDict(extra="ignore")  # 容忍控制面新增字段（前向兼容）
        level: str
        message: str
        seq: Optional[int] = None

    class TaskResult(BaseModel):
        model_config = ConfigDict(extra="ignore")  # 容忍控制面新增字段（前向兼容）
        status: str
        outputUri: Optional[str] = None
        checksum: Optional[str] = None
        sizeBytes: Optional[int] = None
        metrics: Optional[dict[str, Any]] = None
        durationMs: Optional[int] = None
        dryRun: Optional[bool] = None
        leaseToken: Optional[str] = None

    class TaskCancel(BaseModel):
        model_config = ConfigDict(extra="ignore")  # 容忍控制面新增字段（前向兼容）
        reason: str

    class ConfigUpdate(BaseModel):
        model_config = ConfigDict(extra="ignore")  # 容忍控制面新增字段（前向兼容）
        params: dict[str, Any]

    # ---------------- node-agent（组件编排，M3） ----------------

    class NodeGpuInfo(BaseModel):
        model_config = ConfigDict(extra="ignore")  # 容忍控制面新增字段（前向兼容）
        index: int = Field(ge=0)
        vendor: Literal["nvidia", "amd", "ascend"]
        name: str
        driverVersion: Optional[str] = None
        uuid: Optional[str] = None
        memoryTotalBytes: Optional[int] = None
        memoryUsedBytes: Optional[int] = None
        utilPercent: Optional[float] = None
        tempC: Optional[float] = None
        powerW: Optional[float] = None
        rocmVersion: Optional[str] = None
        cudaVersion: Optional[str] = None
        unifiedMemory: Optional[bool] = None

    class NodeEnv(BaseModel):
        model_config = ConfigDict(extra="ignore")  # 容忍控制面新增字段（前向兼容）
        gpus: list[NodeGpuInfo]
        driverVersion: Optional[str] = None
        rocmVersion: Optional[str] = None
        cudaVersion: Optional[str] = None
        pythonVersion: Optional[str] = None
        os: Optional[str] = None
        kernel: Optional[str] = None
        cpuCores: Optional[int] = None
        cpuModel: Optional[str] = None
        diskTotalBytes: Optional[int] = None
        diskFreeBytes: Optional[int] = None
        memTotalBytes: Optional[int] = None
        memFreeBytes: Optional[int] = None
        dockerVersion: Optional[str] = None
        arch: Optional[str] = None

    class ComponentPort(BaseModel):
        model_config = ConfigDict(extra="ignore")  # 容忍控制面新增字段（前向兼容）
        name: str
        containerPort: int = Field(ge=1)
        hostPort: Optional[int] = None
        protocol: Literal["tcp", "udp"] = "tcp"

    class ComponentResources(BaseModel):
        model_config = ConfigDict(extra="ignore")  # 容忍控制面新增字段（前向兼容）
        cpu: Optional[float] = None
        memory: Optional[int] = None
        gpuCount: Optional[int] = None
        gpuIndexes: Optional[list[int]] = None

    class ComponentSpec(BaseModel):
        model_config = ConfigDict(extra="ignore")  # 容忍控制面新增字段（前向兼容）
        componentId: Optional[str] = None
        role: RuntimeType
        name: str
        image: str
        tag: str
        replicas: Optional[int] = None
        env: Optional[dict[str, str]] = None
        ports: Optional[list[ComponentPort]] = None
        resources: Optional[ComponentResources] = None
        volumes: Optional[list[str]] = None
        restartPolicy: Optional[Literal["no", "on-failure", "unless-stopped", "always"]] = None
        command: Optional[list[str]] = None
        logLevel: Optional[str] = None

    class ComponentStatus(BaseModel):
        model_config = ConfigDict(extra="ignore")  # 容忍控制面新增字段（前向兼容）
        componentId: str
        role: RuntimeType
        name: str
        status: Literal["pending", "deploying", "running", "stopping", "stopped",
                        "failed", "upgrading", "uninstalling"]
        containerId: Optional[str] = None
        image: Optional[str] = None
        tag: Optional[str] = None
        ports: Optional[list[ComponentPort]] = None
        resources: Optional[ComponentResources] = None
        startedAt: Optional[str] = None
        errorMessage: Optional[str] = None
        logLevel: Optional[str] = None

    class NodeAgentRegister(BaseModel):
        model_config = ConfigDict(extra="ignore")  # 容忍控制面新增字段（前向兼容）
        hostname: str
        ipAddress: Optional[str] = None
        agentVersion: str
        image: Optional[str] = None
        imageDigest: Optional[str] = None
        env: NodeEnv
        capability: Optional[dict] = None
        components: list[ComponentStatus] = Field(default_factory=list)

    class NodeAgentHeartbeat(BaseModel):
        model_config = ConfigDict(extra="ignore")  # 容忍控制面新增字段（前向兼容）
        ts: Optional[str] = None
        loadAvg: Optional[float] = None
        memFreeBytes: Optional[int] = None
        diskFreeBytes: Optional[int] = None
        components: list[ComponentStatus] = Field(default_factory=list)
        metrics: list[dict[str, Any]] = Field(default_factory=list)

    class ComponentLog(BaseModel):
        model_config = ConfigDict(extra="ignore")  # 容忍控制面新增字段（前向兼容）
        componentId: str
        stream: Literal["stdout", "stderr"]
        seq: Optional[int] = None
        lines: list[str]

    class NodeCmdQuery(BaseModel):
        model_config = ConfigDict(extra="ignore")  # 容忍控制面新增字段（前向兼容）
        from_: Optional[str] = Field(default=None, alias="from")
        to: Optional[str] = None
        cmd: Optional[str] = None
        session: Optional[str] = None
        data: Optional[str] = None
        rows: Optional[int] = None
        cols: Optional[int] = None
        path: Optional[str] = None
        name: Optional[str] = None
        size: Optional[int] = None
        offset: Optional[int] = None
        seq: Optional[int] = None
        sha256: Optional[str] = None
        keyword: Optional[str] = None
        level: Optional[str] = None
        page: int = 1
        size: int = 100

    class NodeCmd(BaseModel):
        model_config = ConfigDict(extra="ignore", populate_by_name=True)
        commandId: str
        command: Literal["deploy", "reconfigure", "start", "stop", "restart", "retry", "upgrade", "uninstall",
                         "log_tail", "log_search", "set_log_level", "update_agent", "run_job", "prune", "stats", "inspect", "diagnose", "exec", "exec_start", "exec_poll", "exec_input", "exec_resize", "exec_close",
                         "file_list", "file_upload_begin", "file_upload_chunk", "file_upload_end", "file_upload_cancel",
                         "file_download_begin", "file_download_chunk", "file_download_end"]
        componentId: Optional[str] = None
        spec: Optional[ComponentSpec] = None
        image: Optional[str] = None
        tag: Optional[str] = None
        level: Optional[str] = None
        tail: Optional[int] = None
        query: Optional[NodeCmdQuery] = None
        timeoutSeconds: Optional[int] = None

    class NodeCmdAck(BaseModel):
        model_config = ConfigDict(extra="ignore")  # 容忍控制面新增字段（前向兼容）
        commandId: str
        accepted: bool
        reason: Optional[str] = None

    class NodeCmdResult(BaseModel):
        model_config = ConfigDict(extra="ignore")  # 容忍控制面新增字段（前向兼容）
        commandId: str
        componentId: Optional[str] = None
        command: Optional[str] = None
        ok: bool
        message: Optional[str] = None
        component: Optional[ComponentStatus] = None
        logLines: Optional[list[str]] = None
        total: Optional[int] = None


PAYLOAD_MODEL: dict[MessageType, type[BaseModel]] = {
    MessageType.AUTH: WsPayloads.Auth,
    MessageType.AUTH_ACK: WsPayloads.AuthAck,
    MessageType.NODE_REGISTER: WsPayloads.NodeRegister,
    MessageType.NODE_STATUS: WsPayloads.NodeStatus,
    MessageType.TASK_ASSIGN: WsPayloads.TaskAssign,
    MessageType.TASK_ACK: WsPayloads.TaskAck,
    MessageType.TASK_PROGRESS: WsPayloads.TaskProgress,
    MessageType.TASK_SNAPSHOT: WsPayloads.TaskSnapshot,
    MessageType.TASK_LOG: WsPayloads.TaskLog,
    MessageType.TASK_RESULT: WsPayloads.TaskResult,
    MessageType.TASK_ERROR: ErrorInfo,
    MessageType.TASK_CANCEL: WsPayloads.TaskCancel,
    MessageType.CONFIG_UPDATE: WsPayloads.ConfigUpdate,
    MessageType.GPU_REGISTER: WsPayloads.GpuRegister,
    MessageType.GPU_REPORT: WsPayloads.GpuReport,
    MessageType.GPU_REPORT_ACK: WsPayloads.GpuReportAck,
    MessageType.GPU_KILL_PROCESS: WsPayloads.GpuKillProcess,
    MessageType.GPU_KILL_RESULT: WsPayloads.GpuKillResult,
    MessageType.NODE_AGENT_REGISTER: WsPayloads.NodeAgentRegister,
    MessageType.NODE_AGENT_HEARTBEAT: WsPayloads.NodeAgentHeartbeat,
    MessageType.COMPONENT_STATUS: WsPayloads.ComponentStatus,
    MessageType.COMPONENT_LOG: WsPayloads.ComponentLog,
    MessageType.NODE_CMD: WsPayloads.NodeCmd,
    MessageType.NODE_CMD_ACK: WsPayloads.NodeCmdAck,
    MessageType.NODE_CMD_RESULT: WsPayloads.NodeCmdResult,
}


TASK_SPEC_MODEL: dict[RuntimeType, type[BaseModel]] = {
    RuntimeType.MODEL_PULLER: WsPayloads.PullSpec,
    RuntimeType.MODEL_COMPRESSOR: WsPayloads.CompressSpec,
    RuntimeType.MODEL_TRAINER: WsPayloads.TrainSpec,
    RuntimeType.OLLAMA_WORKER: WsPayloads.ServeSpec,
    RuntimeType.MODEL_INFERENCE_WORKER: WsPayloads.ServeSpec,
    RuntimeType.IMAGEGEN_WORKER: WsPayloads.ImageGenTaskSpec,
    RuntimeType.DATASET_IMPORTER: WsPayloads.PullSpec,
    RuntimeType.MODEL_SCANNER: WsPayloads.AssetScanSpec,
    RuntimeType.DATASET_SCANNER: WsPayloads.DatasetScanSpec,
    RuntimeType.DATASET_TRANSFORMER: WsPayloads.DatasetTransformSpec,
    RuntimeType.DATASET_INDEXER: WsPayloads.DatasetIndexSpec,
}


class WsEnvelope(BaseModel):
    model_config = ConfigDict(extra="ignore")  # 容忍控制面新增字段（前向兼容）

    type: MessageType
    msgId: str = Field(min_length=1)
    taskId: Optional[str] = None
    runtimeType: RuntimeType
    nodeId: str = Field(min_length=1)
    tenantId: int = Field(ge=0)
    timestamp: int = Field(ge=0)
    traceId: Optional[str] = None
    payload: Optional[dict[str, Any]] = None


def validate_message(data: dict[str, Any]) -> WsEnvelope:
    """解析信封并按其 type 校验 payload，返回强类型 WsEnvelope。"""
    envelope = WsEnvelope.model_validate(data)
    payload_model = PAYLOAD_MODEL.get(envelope.type)
    if payload_model is not None:
        if envelope.payload is None:
            raise ValueError(f"payload required for message type {envelope.type.value}")
        payload_model.model_validate(envelope.payload)
    if envelope.type is MessageType.TASK_ASSIGN and envelope.payload is not None:
        assign = WsPayloads.TaskAssign.model_validate(envelope.payload)
        TASK_SPEC_MODEL[assign.component].model_validate(assign.spec)
    return envelope
