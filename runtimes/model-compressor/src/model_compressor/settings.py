# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""model-compressor 配置（MAAS_ 前缀环境变量）。"""

from __future__ import annotations

from pathlib import Path

from pydantic_settings import BaseSettings, SettingsConfigDict


class CompressorSettings(BaseSettings):
    """压缩器配置。"""

    model_config = SettingsConfigDict(env_prefix="MAAS_", env_file=".env", extra="ignore")

    hub_url: str = "ws://localhost:8087/ws/compress"   # 压缩编排 hub 地址
    bootstrap_token: str = ""                          # 静态 token
    node_id: str = "compressor-local"                  # 节点唯一标识
    compressor_backends: str = "gptq,awq,prune"              # 可承接的压缩方法（逗号分隔）
    tenant_id: int = 0                                 # 租户 ID
    admin_url: str = ""                                # admin-service 内部地址（启动读取平台设置）

    minio_endpoint: str = "localhost:9000"             # MinIO 地址（不含 scheme）
    minio_access_key: str = ""
    minio_secret_key: str = ""
    minio_secure: bool = False

    dry_run: bool = True                               # 默认 dry-run；GGUF 真实压缩需 false
    dry_run_steps: int = 4                             # 模拟压缩步数
    dry_run_step_seconds: float = 0.5                  # 每步耗时（秒）
    dry_run_output_name: str = "quantized_model.json"  # 产物文件名

    # ---- GGUF 真实压缩（llama.cpp） ----
    models_cache: Path = Path("/data/models")          # 源模型缓存目录
    work_dir: Path = Path("/data/compressor")          # 临时工作目录
    keep_failed_work: bool = False                     # 失败时保留 work dir 与日志
    llamacpp_quantize_bin: str = "/app/llama-quantize" # llama-quantize 可执行文件
    gguf_converter: str = "/app/convert_hf_to_gguf.py" # HF→GGUF 转换脚本
    gpu_lease_enabled: bool = False                    # 是否启用 GPU Governor 租约
    gpu_governor_uri: str = "http://maas-gateway:8080" # GPU Governor 内部地址
    gpu_lease_max_wait_ms: int = 300000                # 最大排队等待（毫秒）
    gpu_lease_poll_ms: int = 2000                      # 队列轮询间隔（毫秒）
    gpu_lease_ttl_s: int = 600                         # 租约 TTL（秒）
    gpu_lease_heartbeat_s: int = 60                    # 续租周期（秒）
    gpu_model_mb: int = 8192                           # 压缩任务默认预算
    # 低内存加载：避免大模型加载阶段把宿主/容器内存打爆
    compressor_device_map: str = "auto"                # auto / cpu / balanced（cpu 最省显存但很慢）
    compressor_low_cpu_mem: bool = True                # transformers low_cpu_mem_usage
    memory_guard_enabled: bool = True                  # 加载前检查主机/cgroup 可用内存
    host_memory_factor: float = 1.2                    # 预计峰值 = 源模型大小 × factor
    host_memory_reserve_mb: int = 4096                 # 主机安全余量（MiB）
    cgroup_memory_reserve_mb: int = 2048               # 容器安全余量（MiB）
    qos_enabled: bool = True                           # BATCH 启动准入
    qos_uri: str = "http://maas-gateway:8080"          # GPU QoS 内部地址
    qos_admission_max_wait_s: float = 300.0            # 交互 demand 清空等待上限
    qos_priority: int = 40                             # BATCH 优先级
    qos_ttl_s: int = 600                               # BATCH demand TTL
    qos_heartbeat_s: int = 60                          # BATCH demand 心跳
