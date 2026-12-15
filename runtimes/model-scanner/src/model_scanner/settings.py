# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""model-scanner 配置：全部可用 MAAS_ 前缀环境变量覆盖。"""

from __future__ import annotations

from pathlib import Path

from pydantic_settings import BaseSettings, SettingsConfigDict


class ScannerSettings(BaseSettings):
    """收尾扫描器配置。"""

    model_config = SettingsConfigDict(env_prefix="MAAS_", env_file=".env", extra="ignore")

    # ---- WebSocket / 节点身份 ----
    hub_url: str = "ws://localhost:8081/ws/runtime"   # Java hub 地址
    bootstrap_token: str = ""                          # 静态 bootstrap token（与后端一致）
    node_id: str = "scanner-local"                     # 节点唯一标识
    tenant_id: int = 0                                 # 租户 ID，M0 固定 0

    # ---- MinIO ----
    minio_endpoint: str = "localhost:9000"             # MinIO 地址（不含 scheme）
    minio_access_key: str = ""                         # AK
    minio_secret_key: str = ""                         # SK
    minio_secure: bool = False                         # 是否 https
    minio_bucket: str = "maas-models"                  # 模型桶

    # ---- 平台设置（admin-service） ----
    admin_url: str = ""                                # admin-service 内部地址；非空则启动读取平台设置

    # ---- 扫描行为 ----
    staging_dir: Path = Path("./data/scanner")         # 临时目录（仅用于需要本地校验的场景）
    verify_hashes: bool = True                         # 是否对清单中的哈希做抽样校验
    hash_max_bytes: int = 64 * 1024 * 1024             # 超过该字节数的文件不重算 sha256（仅比大小）
    metadata_max_bytes: int = 4 * 1024 * 1024          # 元数据小文件读取上限
    progress_throttle_s: float = 1.0                   # 进度上报节流（秒）
    max_concurrency: int = 1                           # 每节点并发扫描任务上限（默认 1，避免重活叠加）
    variant_concurrency: int = 1                       # 单任务内多变体并行上限（默认 1）
    sandbox_available: bool = False                    # 是否具备沙箱能力（无则降级并标注）

    # ---- SBOM / 溯源 ----
    sbom_enabled: bool = True                          # 是否生成 SBOM（有 cdxgen 用其，否则最小 CycloneDX）
    cdxgen_bin: str = "cdxgen"                         # cdxgen 可执行文件（缺失时降级）
    provenance_enabled: bool = True                    # 是否生成溯源 JSON
    provenance_kit_enabled: bool = False               # 是否调用 provenance sidecar 做血缘识别
    provenance_url: str = ""                           # provenance sidecar 地址（如 http://provenance:8097）
    provenance_mode: str = "metadata"                  # metadata/weights
    provenance_timeout_s: int = 120                    # 单变体溯源调用超时（秒）

    # ---- ClamAV（none=关闭；inprocess=同容器子进程；clamd=隔离守护进程/沙箱） ----
    clamav_enabled: bool = False                       # 是否启用 ClamAV 扫描
    clamav_mode: str = "none"                           # none/inprocess/clamd
    clamav_bin: str = "clamscan"                       # inprocess 模式可执行文件
    clamav_clamdscan_bin: str = "clamdscan"            # clamd 模式客户端可执行文件
    clamav_socket: str = "/run/clamav/clamd.sock"      # clamd LocalSocket
    clamav_db_dir: str = ""                            # 病毒库目录（空=默认）
    clamav_timeout_s: int = 120                        # 单文件扫描超时（秒）

    # ---- 条件恶意扫描（pickle 类格式，进程内静态） ----
    malware_scan_enabled: bool = True                  # 是否启用恶意扫描
    malware_max_bytes: int = 0                         # 文件读取/深度扫描上限（字节；0=按 容器内存-预留 自动）
    malware_probe_timeout_s: int = 60                  # 外部恶意扫描受限子进程超时（秒）
    malware_probe_mem_mb: int = 0                      # 外部恶意扫描子进程内存上限（MB；0=按容器内存-预留 自动）
    malware_memory_reserve_mb: int = 512               # 为扫描主进程/系统预留内存（MB），其余用于深度扫描阈值

    # ---- ONNX 深度校验（受限子进程执行：rlimit 内存/CPU + 超时，超限降级为不可判定） ----
    onnx_deep_check: bool = True                       # 是否启用 onnx.checker 深度校验（未装自动降级）
    onnx_max_bytes: int = 256 * 1024 * 1024            # 超过该字节数降级为结构级校验
    onnx_check_strict: bool = False                    # true=算子/opset 未注册也判为失败；false=降级为 warn（不可判定）
    report_history_keep: int = 10                       # 保留最近 N 版扫描报告（_scan/）
    onnx_check_timeout_s: int = 45                     # 深度校验子进程超时（秒），超时记不可判定
    onnx_check_mem_mb: int = 1024                      # 深度校验子进程内存上限（RLIMIT_AS，MB；0=不限）
    onnx_check_cpu_s: int = 0                          # 深度校验子进程 CPU 上限（RLIMIT_CPU，秒；0=取超时值）
