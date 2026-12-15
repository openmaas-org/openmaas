# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""model-ollama-worker 配置（MAAS_ 前缀环境变量）。"""

from __future__ import annotations

from pydantic_settings import BaseSettings, SettingsConfigDict


class ServerSettings(BaseSettings):
    """推理器配置（Ollama 后端，支持 HF→Ollama 导入）。"""

    model_config = SettingsConfigDict(env_prefix="MAAS_", env_file=".env", extra="ignore")

    hub_url: str = "ws://localhost:8085/ws/serving"   # serving hub 地址
    bootstrap_token: str = ""                          # 静态 token
    node_id: str = "model-ollama-worker-local"         # 节点唯一标识
    tenant_id: int = 0                                 # 租户 ID

    mode: str = "real"                                 # real=Ollama；dry_run=mock
    advertise_host: str = "model-ollama-worker"        # endpointUrl 对外主机名
    advertise_port: int = 0                            # endpointUrl 对外端口（0=使用监听端口）
    default_port: int = 8000                           # Ollama worker HTTP 端口
    ollama_url: str = "http://ollama:11434"            # Ollama 服务地址
    ollama_model: str = "qwen2.5:0.5b"                 # 回落模型标签（s3 之外的场景）
    ollama_think: bool = False                         # 是否启用思考链；关闭时优先返回 content
    max_new_tokens: int = 128                          # 单次生成上限
    models_cache: str = "/data/models"                 # 共享模型缓存根目录
    model_cache_max_bytes: int = 200 * 1024 ** 3        # 缓存容量上限（默认 200GiB）
    model_cache_base_ttl_days: int = 30                 # 基模缓存 TTL
    model_cache_adapter_ttl_days: int = 7               # adapter 缓存 TTL
    model_cache_high_watermark: int = 85                # 磁盘高水位
    model_cache_low_watermark: int = 75                 # 磁盘低水位
    model_cache_gc_interval_s: int = 21600              # GC 周期（秒）
    model_cache_gc_enabled: bool = True                 # 是否启用共享缓存 GC
    model_cache_lease_ttl_s: int = 300                   # 缓存 lease TTL（秒）
    model_cache_lease_heartbeat_s: int = 60              # 缓存 lease 续租周期（秒）
    gpu_lease_enabled: bool = False                    # 是否启用 GPU Governor 租约
    gpu_node_id: str = ""                              # 目标 GPU 节点 ID（空=自动选择）
    gpu_governor_uri: str = "http://maas-gateway:8080" # GPU Governor 内部地址
    gpu_lease_max_wait_ms: int = 300000                # 基础租约最大排队等待（毫秒）
    gpu_endpoint_max_wait_ms: int = 0                  # endpoint 租约最大等待；0=预算不足立即拒绝
    gpu_lease_poll_ms: int = 2000                      # 队列轮询间隔（毫秒）
    gpu_lease_ttl_s: int = 600                         # 租约 TTL（秒）
    gpu_lease_heartbeat_s: int = 60                    # 续租周期（秒）
    gpu_base_mb: int = 512                             # Ollama 进程基础租约
    gpu_model_mb: int = 8192                           # 单 endpoint 模型租约
    ollama_guard_enabled: bool = True                  # 是否巡检并卸载绕过 Ollama worker 的驻留模型
    ollama_guard_interval_s: int = 30                  # Ollama 巡检周期（秒）
    ollama_guard_grace_checks: int = 2                 # 连续命中后才卸载，避免加载竞态
    ollama_max_active_endpoints: int = 1               # 单 worker 最大活跃 Ollama endpoint
    ollama_idle_ttl_s: int = 300                       # endpoint 空闲卸载阈值（秒）；0=禁用
    gpu_stats_interval_s: int = 60                     # worker 可观测性快照上报周期（秒）
    gpu_telemetry_enabled: bool = True                 # 是否上报 guard/idle/cache 事件与快照

    minio_endpoint: str = "localhost:9000"             # MinIO 地址（下载模型用）
    minio_access_key: str = ""
    minio_secret_key: str = ""
    minio_secure: bool = False
