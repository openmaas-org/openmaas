# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""node-agent 配置（MAAS_ 前缀环境变量）。"""

from __future__ import annotations

from pydantic_settings import BaseSettings, SettingsConfigDict


class NodeAgentSettings(BaseSettings):
    """节点代理配置。"""

    model_config = SettingsConfigDict(env_prefix="MAAS_", env_file=".env", extra="ignore")

    # ---- WS / 节点身份 ----
    hub_url: str = "ws://localhost:18080/ws/node-agent"  # 管理面网关 WS
    bootstrap_token: str = ""                             # 首次注册 token
    node_id: str = ""                                     # 空则按 machine-id + GPU UUID 生成
    node_name: str = ""                                   # 空则 hostname
    tenant_id: int = 0
    agent_version: str = "0.4.35"
    agent_image: str = ""                                 # MAAS_AGENT_IMAGE（期望/自身镜像）
    agent_image_digest: str = ""                          # MAAS_AGENT_IMAGE_DIGEST（自身镜像摘要）

    # ---- 采集（宿主覆盖，由 install 脚本传入；空则容器内探测） ----
    ip_address: str = ""                                  # MAAS_IP_ADDRESS
    os_name: str = ""                                     # MAAS_OS（发行版）
    disk_total_bytes: int = 0                             # MAAS_DISK_TOTAL_BYTES
    disk_free_bytes: int = 0                              # MAAS_DISK_FREE_BYTES
    mem_total_bytes: int = 0                              # MAAS_MEM_TOTAL_BYTES
    mem_free_bytes: int = 0                               # MAAS_MEM_FREE_BYTES
    cpu_cores: int = 0                                    # MAAS_CPU_CORES
    cpu_model: str = ""                                   # MAAS_CPU_MODEL（CPU 型号）
    vendor: str = ""                                      # 空则自动探测：nvidia/amd
    jetson: bool = False                                  # Jetson/Tegra（宿主传入）
    gpu_name: str = ""                                    # 宿主传入的 GPU 型号
    sysfs_drm_root: str = "/sys/class/drm"
    sysfs_root: str = "/host-sys"                         # 宿主 /sys（只读挂载）
    device_tree_root: str = "/host-proc-device-tree"      # 宿主 /proc/device-tree（只读挂载）

    # ---- GPU 上报（合并 gpu-agent，经 /ws/gpu 上报 scheduler） ----
    gpu_enabled: bool = True
    gpu_hub_url: str = ""                                 # 空则由 hub_url 推导（/ws/node-agent → /ws/gpu）

    # ---- Docker 组件 ----
    docker_enabled: bool = True
    docker_network: str = ""                              # 空则不指定网络
    component_prefix: str = "maas-"
    component_prune_grace_s: int = 600          # 失效组件容器回收宽限期（秒）
    tz: str = "Asia/Shanghai"                             # 组件/自身容器时区（MAAS_TZ；可被组件 env.TZ 覆盖）
    training_url: str = "http://training-orchestration:8083"  # 作业事件上报目标（MAAS_TRAINING_URL）
    internal_token: str = ""                               # 内部接口令牌（MAAS_INTERNAL_TOKEN，F1）
    job_keep_container: bool = False                       # 作业结束后保留容器（MAAS_JOB_KEEP_CONTAINER）
    # ---- 作业资源治理（P0.2） ----
    job_no_swap: bool = True                               # 作业禁用 swap：memswap_limit=mem_limit
    build_cgroup_parent: str = ""                          # 构建组件 cgroup 父级（如 maas-build.slice）
    job_cgroup_parent: str = ""                            # 作业 cgroup 父级（如 maas-batch.slice；空=默认）
    job_cpu_shares: int = 256                              # 作业 CPU 相对权重（争用时低于管理面）
    job_cpuset_cpus: str = ""                              # 作业绑核（如 8-31；空=不绑核）
    job_pids_limit: int = 2048                             # 作业 PID 上限
    job_shm_size_bytes: int = 2 * 1024 * 1024 * 1024       # 作业 /dev/shm 大小（默认 2GiB）
    job_oom_score_adj: int = 500                           # 作业 OOM 倾向（宿主压力时优先杀作业）
    job_init: bool = True                                  # 使用 tini 回收僵尸进程
    job_log_max_size: str = "50m"                          # 作业容器日志单文件上限
    job_log_max_file: int = 3                              # 作业容器日志保留文件数
    docker_timeout: int = 3600                             # Docker API/日志流读取超时秒（MAAS_AGENT_DOCKER_TIMEOUT；避免长静默误杀）
    job_reconcile: bool = True                             # 回收孤儿作业容器（MAAS_AGENT_JOB_RECONCILE）
    job_reconcile_interval: int = 60                       # 对账间隔秒（MAAS_AGENT_JOB_RECONCILE_INTERVAL）

    # ---- 日志 ----
    log_dir: str = "/var/log/maas"
    log_retention_days: int = 7
