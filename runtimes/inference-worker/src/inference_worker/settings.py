# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""inference-worker 配置（MAAS_ 前缀环境变量）。"""

from __future__ import annotations

from pathlib import Path

from pydantic import field_validator
from pydantic_settings import BaseSettings, SettingsConfigDict


class InferenceSettings(BaseSettings):
    """推理运行时配置。"""

    model_config = SettingsConfigDict(env_prefix="MAAS_", env_file=".env", extra="ignore")

    # ---- WS / 节点身份（复用 inference worker 的 serving hub 通道） ----
    hub_url: str = "ws://localhost:8085/ws/serving"   # serving hub 地址
    bootstrap_token: str = ""                          # 静态 bootstrap token
    node_id: str = "inference-local"                   # 节点唯一标识
    tenant_id: int = 0                                 # 租户 ID

    # ---- 推理后端 ----
    backend: str = "auto"                              # auto/vllm/transformers/dry-run
    precision: str = ""                                # bf16/fp16/fp32；空=按设备默认
    device: str = "auto"                               # auto/rocm/cuda/cpu/dry-run
    dry_run: bool = False                              # true=不加载模型，返回 mock
    advertise_host: str = "inference-worker"          # endpointUrl 对外主机名
    advertise_port: int = 0                            # endpointUrl 对外端口；0=使用监听端口
    default_port: int = 8000                           # HTTP 监听端口
    max_new_tokens: int = 256                          # 单次生成上限
    max_loras: int = 1                                 # vLLM 最大并发 LoRA 数
    max_lora_rank: int = 16                            # vLLM 最大 LoRA rank
    # vLLM 显存利用率；None=使用 vLLM 自动预算（推荐）。
    # 环境变量 MAAS_VLLM_GPU_MEM_UTIL 可显式覆盖为 0.05~0.95。
    vllm_gpu_mem_util: float | None = None

    @field_validator("vllm_gpu_mem_util", mode="before")
    @classmethod
    def _blank_gpu_mem_as_none(cls, value: object) -> object:
        """空字符串表示 auto（compose/Helm 传空值时不报错）。"""
        return None if value is None or (isinstance(value, str) and not value.strip()) else value

    # ---- llama.cpp（GGUF） ----
    llamacpp_bin: str = "/app/llama-server"            # llama-server 可执行文件
    llamacpp_port: int = 18011                         # llama-server 本地监听端口
    llamacpp_ngl: int = 999                            # GPU offload 层数；CPU 时自动置 0
    llamacpp_startup_timeout_s: int = 300              # 加载/健康等待超时
    idle_ttl_s: float = 0.0                            # 空闲卸载阈值（秒，0=禁用；M2）
    gpu_lease_enabled: bool = False                    # 是否启用 GPU Governor 租约
    gpu_governor_uri: str = "http://maas-gateway:8080" # GPU Governor 内部地址
    gpu_lease_max_wait_ms: int = 300000                # 最大排队等待（毫秒）
    gpu_lease_poll_ms: int = 2000                      # 队列轮询间隔（毫秒）
    gpu_lease_ttl_s: int = 600                         # 租约 TTL（秒）
    gpu_lease_heartbeat_s: int = 60                    # 续租周期（秒）
    gpu_base_mb: int = 512                             # 进程 CUDA context 基础租约
    gpu_default_mb: int = 8192                         # 无法计算预算时的默认模型租约

    # ---- 子进程日志（entrypoint tee → tailer → TASK_LOG） ----
    capture_child_logs: bool = True                    # 是否采集 vLLM/llama.cpp 子进程日志
    log_file: Path = Path("/var/log/maas/inference-worker.log")  # entrypoint tee 文件
    log_tail_interval_s: float = 0.5                   # tail 轮询间隔（秒）

    # ---- 本地模型缓存 ----
    models_cache: Path = Path("/data/models")          # 共享缓存根目录（cache/v1/...）
    model_cache_max_bytes: int = 200 * 1024 ** 3       # 缓存容量上限（默认 200GiB）
    model_cache_base_ttl_days: int = 30                # 基模未使用保留天数
    model_cache_adapter_ttl_days: int = 7              # 适配器未使用保留天数
    model_cache_high_watermark: int = 85               # 磁盘高水位（触发 LRU）
    model_cache_low_watermark: int = 75                # 磁盘低水位（回收到此值以下）
    model_cache_gc_interval_s: int = 21600             # GC 周期（秒，默认 6h）
    model_cache_gc_enabled: bool = True                # 是否启用后台 GC
    model_cache_lease_ttl_s: int = 300                 # 共享缓存 lease TTL（秒）
    model_cache_lease_heartbeat_s: int = 60            # lease 续租周期（秒）
    gpu_telemetry_enabled: bool = True                 # 是否上报 GPU 事件/快照
    gpu_stats_interval_s: int = 60                     # worker 快照上报周期（秒）
    gpu_qos_enabled: bool = True                       # 交互请求登记 GPU QoS demand
    gpu_qos_uri: str = "http://maas-gateway:8080"      # GPU QoS 内部地址
    gpu_qos_ttl_s: int = 90                            # demand TTL（秒）
    gpu_qos_heartbeat_s: int = 15                      # demand 心跳（秒）
    gpu_qos_priority: int = 10                         # 交互优先级
    gpu_qos_deadline_ms: int = 30000                   # 业务 deadline（毫秒）

    # ---- MinIO ----
    minio_endpoint: str = "localhost:9000"             # MinIO 地址（不含 scheme）
    minio_access_key: str = ""                         # AK
    minio_secret_key: str = ""                         # SK
    minio_secure: bool = False                         # 是否 https
