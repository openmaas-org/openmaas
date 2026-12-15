# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""imagegen-worker 配置（MAAS_ 前缀环境变量）。"""

from __future__ import annotations

from pathlib import Path

from pydantic import field_validator
from pydantic_settings import BaseSettings, SettingsConfigDict


class ImageGenSettings(BaseSettings):
    """文生图运行时配置。"""

    model_config = SettingsConfigDict(env_prefix="MAAS_", env_file=".env", extra="ignore")

    # ---- WS / 节点身份 ----
    hub_url: str = "ws://localhost:8085/ws/serving"   # serving runtime hub
    bootstrap_token: str = ""                          # 静态 bootstrap token
    node_id: str = "imagegen-worker-1"                 # 节点唯一标识
    tenant_id: int = 0                                 # 租户 ID（M0 固定 0）

    # ---- 引擎 ----
    imagegen_backend: str = "diffusers"                # diffusers/auto/dry-run
    imagegen_device: str = "auto"                      # auto/cpu/gpu/rocm/cuda
    imagegen_require_gpu: bool = False                 # true=缺少 GPU 时启动失败，禁止静默回退 CPU
    imagegen_dtype: str = "auto"                       # auto/float16/bfloat16/float32
    imagegen_max_resolution: int = 1024                # 能力上报最大边长
    imagegen_steps: int = 30                           # 默认步数（任务可覆盖）
    imagegen_cfg: float = 7.0                          # 默认 CFG
    imagegen_scheduler: str = "euler"                  # 默认采样器
    imagegen_watermark: bool = False                   # 是否启用默认水印
    imagegen_watermark_text: str = "AI-MaaS"           # 水印文字
    imagegen_nsfw: bool = False                        # 是否启用 NSFW 检测（需分类器，否则 fail-closed）
    imagegen_nsfw_model_uri: str = ""                  # NSFW 模型 s3:// 前缀
    imagegen_nsfw_model_digest: str = ""               # NSFW 模型不可变 digest
    imagegen_nsfw_threshold: float = 0.85              # 触发拦截的概率阈值
    imagegen_output_bucket: str = "maas-app"        # 默认输出桶
    imagegen_local_files_only: bool = True             # 仅使用本地权重/配置，禁止运行时访问 HF
    imagegen_idle_ttl_s: float = 180.0                # 空闲卸载阈值（秒，0=常驻；本地缓存加载快，默认 3 分钟）
    imagegen_memory_guard_enabled: bool = False         # 加载前检查主机/cgroup 内存
    imagegen_staged_qwen: bool = False                # Qwen 分阶段加载（PoC，默认关闭）
    imagegen_staged_qwen_peak_mb: int = 40960         # Qwen 标准任务 GPU 峰值预算（MiB，40GiB）
    imagegen_staged_qwen_long_peak_mb: int = 45056    # Qwen 长任务 GPU 峰值预算（MiB，44GiB）
    imagegen_staged_qwen_host_mb: int = 20480         # Qwen 分阶段主机内存预算（MiB，不含 GPU 权重）
    imagegen_gpu_headroom_mb: int = 4096              # 任务准入最低空闲显存余量（MiB）
    imagegen_long_prompt_tokens: int = 1024           # 超过该 token 数按长任务预算
    imagegen_long_resolution_pixels: int = 262144     # 超过 512×512 按长任务预算
    imagegen_long_steps: int = 4                      # 超过该步数按长任务预算
    imagegen_max_prompt_tokens: int = 2048            # 单段 prompt 最大 token 数
    imagegen_oom_min_free_mb: int = 8192              # OOM 卸载后最低空闲显存（MiB）
    imagegen_oom_restart_enabled: bool = True         # 卸载后显存仍不足时重启 worker
    imagegen_condition_area: int = 512                # staged 条件图编码面积边长（512/1024）
    imagegen_staged_z_image: bool = False             # Z-Image 分阶段加载（PoC，默认关闭）
    imagegen_staged_z_peak_mb: int = 13312            # Z-Image 分阶段峰值预算（MiB）
    imagegen_qwen_cpu_offload: bool = False           # Qwen 全量模式启用 model_cpu_offload
    imagegen_quantized_transformer_enabled: bool = False # 量化 transformer loader（尚未通过 E2E）
    imagegen_host_memory_factor: float = 1.15          # 主机内存需求 = 模型体积 × factor + reserve
    imagegen_host_memory_reserve_mb: int = 4096        # 主机内存安全余量（MiB）
    imagegen_cgroup_memory_reserve_mb: int = 4096      # 容器 cgroup 最低剩余（MiB）
    imagegen_gpu_lease_enabled: bool = False              # 是否启用 serving GPU 准入租约（compose 默认开启）
    imagegen_gpu_governor_uri: str = "http://maas-gateway:8080" # serving 内部 Governor 地址
    imagegen_gpu_lease_max_wait_ms: int = 300000          # 最大排队等待（毫秒，默认 5 分钟）
    imagegen_gpu_lease_poll_ms: int = 2000                # 队列轮询间隔（毫秒）
    imagegen_gpu_lease_ttl_s: int = 600                    # residency 租约 TTL（秒）
    imagegen_gpu_lease_heartbeat_s: int = 60               # residency 租约续租周期（秒）
    imagegen_gpu_base_mb: int = 512                        # 进程 CUDA context 基础租约（MiB）
    imagegen_qos_enabled: bool = True                       # 交互 demand 让出计算（soft QoS）
    imagegen_qos_uri: str = "http://maas-gateway:8080"      # QoS demand 服务地址
    imagegen_qos_yield_max_s: int = 120                     # 单次让出上限，防止 batch 饿死
    imagegen_qos_yield_budget_s: int = 180                  # 一个窗口内累计让出预算
    imagegen_qos_yield_window_s: int = 900                  # 累计预算窗口（秒）
    imagegen_qos_yield_cooldown_s: int = 60                 # 预算耗尽后的强制推进窗口（秒）
    imagegen_qos_min_quantum_steps: int = 5                 # 两次让出之间至少推进的步数
    imagegen_qos_poll_s: float = 0.5                        # 让出轮询间隔（秒）

    @field_validator("imagegen_backend")
    @classmethod
    def _check_backend(cls, value: str) -> str:
        normalized = str(value or "").strip().lower()
        if normalized not in ("diffusers", "auto", "dry-run"):
            raise ValueError("imagegen_backend must be diffusers/auto/dry-run")
        return normalized

    @field_validator("imagegen_max_resolution")
    @classmethod
    def _check_resolution(cls, value: int) -> int:
        return max(512, min(2048, int(value)))

    @field_validator("imagegen_condition_area")
    @classmethod
    def _check_condition_area(cls, value: int) -> int:
        value = max(512, min(2048, int(value)))
        return (value // 32) * 32

    # ---- 本地模型缓存（与 inference-worker 共享） ----
    models_cache: Path = Path("/data/models")          # 共享缓存根目录（cache/v1/...）
    model_cache_max_bytes: int = 200 * 1024 ** 3       # 缓存容量上限（200GiB）
    model_cache_base_ttl_days: int = 30                # 基模未使用保留天数
    model_cache_adapter_ttl_days: int = 7              # 适配器未使用保留天数
    model_cache_high_watermark: int = 85               # 磁盘高水位
    model_cache_low_watermark: int = 75                # 磁盘低水位
    model_cache_gc_interval_s: int = 21600             # GC 周期（秒）
    model_cache_gc_enabled: bool = True                # 是否启用后台 GC
    model_cache_lease_ttl_s: int = 300                 # 共享缓存 lease TTL（秒）
    model_cache_lease_heartbeat_s: int = 60            # lease 续租周期（秒）
    gpu_telemetry_enabled: bool = True                 # 是否上报 GPU 事件/快照
    gpu_stats_interval_s: int = 60                     # worker 快照上报周期（秒）

    # ---- MinIO ----
    minio_endpoint: str = "localhost:9000"             # MinIO 地址（不含 scheme）
    minio_access_key: str = ""                         # AK
    minio_secret_key: str = ""                         # SK
    minio_secure: bool = False                         # 是否 https
