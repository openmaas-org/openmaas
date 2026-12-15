# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""model-trainer 配置（MAAS_ 前缀环境变量）。"""

from __future__ import annotations

from pydantic_settings import BaseSettings, SettingsConfigDict


class TrainerSettings(BaseSettings):
    """训练器配置。"""

    model_config = SettingsConfigDict(env_prefix="MAAS_", env_file=".env", extra="ignore")

    hub_url: str = "ws://localhost:8083/ws/runtime"   # 训练编排 hub 地址
    bootstrap_token: str = ""                          # 静态 token
    node_id: str = "trainer-local"                     # 节点唯一标识
    tenant_id: int = 0                                 # 租户 ID
    admin_url: str = ""                                # admin-service 内部地址（启动读取平台设置）

    minio_endpoint: str = "localhost:9000"             # MinIO 地址（不含 scheme）
    minio_access_key: str = ""
    minio_secret_key: str = ""
    minio_secure: bool = False

    dry_run: bool = True                               # M0 默认 dry-run（无 GPU 也可打通链路）
    dry_run_steps: int = 5                             # 模拟训练步数
    dry_run_step_seconds: float = 0.5                  # 每步耗时（秒）
    dry_run_output_name: str = "adapter_model.json"    # 产物文件名

    train_work_dir: str = "/tmp/maas-train"            # 真实训练工作目录（Phase 2）
    train_max_samples: int = 0                         # 训练样本上限（0=全部；CPU 冒烟可设小值）
    train_stream_threshold_mb: int = 256               # 数据集文本文件 ≥ 该大小走流式采样（不落盘）；0=禁用
    train_ckpt_every_steps: int = 0                    # 默认每 N 步保存检查点（0=禁用）
    train_ckpt_every_epochs: int = 0                   # 默认每 M epoch 保存检查点（0=禁用）
    train_ckpt_keep: int = 3                           # 远程保留最近 K 个检查点
    gpu_lease_enabled: bool = False                    # 是否启用 GPU Governor 租约
    gpu_governor_uri: str = "http://maas-gateway:8080" # GPU Governor 内部地址
    gpu_lease_max_wait_ms: int = 300000                # 最大排队等待（毫秒）
    gpu_lease_poll_ms: int = 2000                      # 队列轮询间隔（毫秒）
    gpu_lease_ttl_s: int = 600                         # 租约 TTL（秒）
    gpu_lease_heartbeat_s: int = 60                    # 续租周期（秒）
    gpu_base_mb: int = 512                             # 进程基础租约
    gpu_per_card_mb: int = 0                           # 单卡训练预算；0=按总量减 1GiB
    qos_enabled: bool = True                           # BATCH 准入/可见性 demand
    qos_uri: str = "http://maas-gateway:8080"          # GPU QoS 内部地址
    qos_admission_max_wait_s: float = 300.0            # 交互 demand 清空等待上限
    qos_priority: int = 40                             # BATCH 优先级
    qos_ttl_s: int = 600                               # BATCH demand TTL
    qos_heartbeat_s: int = 60                          # BATCH demand 心跳
    qos_preempt_enabled: bool = False                  # 交互 demand 持续时检查点抢占（默认关闭）
    qos_preempt_min_demand_s: float = 15.0             # 交互 demand 持续多久才抢占
