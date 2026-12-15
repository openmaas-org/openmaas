# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""环境采集：NVIDIA / AMD GPU + 系统信息，输出对齐 NODE_AGENT_REGISTER.env。

- NVIDIA：nvidia-smi --query-gpu=... --format=csv,noheader,nounits
- AMD：sysfs（amdgpu），回退 rocm-smi
- 系统：OS/内核/Python/Docker/磁盘/内存
"""

from __future__ import annotations

import datetime as _dt
import logging
import os
import platform
import shutil
import socket
import subprocess
from pathlib import Path
from typing import Any

from node_agent.settings import NodeAgentSettings

logger = logging.getLogger(__name__)

_MB = 1024 * 1024


def _run(cmd: list[str], timeout: int = 10) -> str:
    """执行命令并返回 stdout（失败返回空串）。"""
    try:
        return subprocess.run(cmd, capture_output=True, text=True, timeout=timeout,
                              check=False).stdout.strip()
    except Exception as ex:  # noqa: BLE001 - 采集失败降级
        logger.debug("command failed %s: %s", cmd, ex)
        return ""


def detect_vendor(settings: NodeAgentSettings) -> str:
    """探测加速器厂商：nvidia/amd/huawei/intel/none（优先 sysfs/NPU 特征）。"""
    if settings.vendor:
        return settings.vendor
    # 昇腾：npu-smi / Ascend 工具链 / davinci 设备
    if shutil.which("npu-smi") or Path("/usr/local/Ascend").exists() or _davinci_devices():
        return "huawei"
    if shutil.which("nvidia-smi"):
        return "nvidia"
    # 按 sysfs 驱动判定（先于全局工具，避免 /opt/rocm 存在误判）
    for dev in Path(settings.sysfs_drm_root).glob("card[0-9]*/device"):
        try:
            uevent = (dev / "uevent").read_text(encoding="utf-8")
        except Exception:  # noqa: BLE001
            continue
        if "DRIVER=amdgpu" in uevent:
            return "amd"
        if "DRIVER=i915" in uevent or "DRIVER=xe" in uevent:
            return "intel"
    if shutil.which("rocm-smi") or Path("/opt/rocm").exists():
        return "amd"
    try:
        if Path(settings.sysfs_root, "devices/gpu.0/load").exists():
            return "nvidia"
    except Exception:  # noqa: BLE001
        pass
    return "none"


def parse_nvidia_csv(output: str) -> list[dict[str, Any]]:
    """解析 nvidia-smi CSV（noheader,nounits）。"""
    gpus: list[dict[str, Any]] = []
    for line in output.splitlines():
        parts = [p.strip() for p in line.split(",")]
        if len(parts) < 9:
            continue
        gpus.append({
            "index": int(parts[0]),
            "vendor": "nvidia",
            "name": parts[1],
            "driverVersion": parts[2],
            "memoryTotalBytes": _mb(parts[3]),
            "memoryUsedBytes": _mb(parts[4]),
            "utilPercent": _num(parts[5]),
            "tempC": _num(parts[6]),
            "powerW": _num(parts[7]),
            "uuid": parts[8],
            "cudaVersion": None,
            "rocmVersion": None,
            "unifiedMemory": False,
        })
    return gpus


def _num(value: str) -> float | None:
    try:
        return float(value)
    except Exception:  # noqa: BLE001 - N/A 等
        return None


def _mb(value: str) -> int | None:
    n = _num(value)
    return None if n is None else int(n) * _MB


def is_tegra(settings: NodeAgentSettings) -> bool:
    """判定 Jetson/Tegra：显式开关、/etc/nv_tegra_release 或 device-tree compatible。"""
    if settings.jetson:
        return True
    if Path("/etc/nv_tegra_release").exists():
        return True
    for name in ("compatible", "model"):
        try:
            if "tegra" in Path(settings.device_tree_root, name).read_text(
                    encoding="utf-8", errors="replace").lower():
                return True
        except Exception:  # noqa: BLE001
            continue
    return Path(settings.sysfs_root, "devices/gpu.0/load").exists()


def _jetson_temp(root: str) -> float | None:
    base = Path(root, "class/thermal")
    if not base.is_dir():
        return None
    fallback: float | None = None
    for zone in sorted(base.glob("thermal_zone*")):
        t = None
        try:
            t = int(Path(zone, "temp").read_text(encoding="utf-8").strip())
        except Exception:  # noqa: BLE001
            continue
        val = t / 1000.0
        try:
            ztype = Path(zone, "type").read_text(encoding="utf-8").strip().lower()
        except Exception:  # noqa: BLE001
            ztype = ""
        if "gpu" in ztype:
            return val
        if fallback is None:
            fallback = val
    return fallback


def collect_jetson(settings: NodeAgentSettings) -> dict[str, Any]:
    """Jetson/Tegra：统一内存 + sysfs 利用率/温度（不依赖容器内 nvidia-smi）。"""
    name = settings.gpu_name
    if not name:
        try:
            name = Path(settings.device_tree_root, "model").read_text(
                encoding="utf-8", errors="replace").strip("\x00 \n")
        except Exception:  # noqa: BLE001
            name = ""
    if not name:
        name = "NVIDIA Jetson"
    load = _read_int(Path(settings.sysfs_root, "devices/gpu.0/load"))
    util = None if load is None else round(load / 10.0, 1)
    total = settings.mem_total_bytes or _mem_total()
    free = settings.mem_free_bytes
    used = None if (total is None or free is None) else max(0, total - free)
    return {
        "index": 0,
        "vendor": "nvidia",
        "name": name,
        "driverVersion": None,
        "uuid": None,
        "memoryTotalBytes": total,
        "memoryUsedBytes": used,
        "utilPercent": util,
        "tempC": _jetson_temp(settings.sysfs_root),
        "powerW": None,
        "rocmVersion": None,
        "cudaVersion": None,
        "unifiedMemory": True,
    }


def collect_nvidia() -> list[dict[str, Any]]:
    """采集 NVIDIA GPU（含卡上进程 PID）。"""
    out = _run(["nvidia-smi",
                "--query-gpu=index,name,driver_version,memory.total,memory.used,"
                "utilization.gpu,temperature.gpu,power.draw,uuid",
                "--format=csv,noheader,nounits"])
    gpus = parse_nvidia_csv(out)
    pids = collect_nvidia_pids()
    for g in gpus:
        g["pids"] = pids.get(g.get("uuid"), [])
    return gpus


def collect_nvidia_pids() -> dict[str, list[int]]:
    """按 GPU UUID 采集计算进程 PID（nvidia-smi compute-apps）。"""
    out = _run(["nvidia-smi", "--query-compute-apps=gpu_uuid,pid", "--format=csv,noheader,nounits"])
    result: dict[str, list[int]] = {}
    for line in out.splitlines():
        parts = [p.strip() for p in line.split(",")]
        if len(parts) < 2:
            continue
        try:
            result.setdefault(parts[0], []).append(int(parts[1]))
        except ValueError:
            continue
    return result


def _read_int(path: Path) -> int | None:
    try:
        return int(path.read_text(encoding="utf-8").strip())
    except Exception:  # noqa: BLE001
        return None


def _rocm_version() -> str | None:
    try:
        return Path("/opt/rocm/.info/version").read_text(encoding="utf-8").strip()
    except Exception:  # noqa: BLE001
        for f in sorted(Path("/opt/rocm/.info").glob("version-*")):
            try:
                return f.read_text(encoding="utf-8").strip()
            except Exception:  # noqa: BLE001
                continue
        return None


def _scan_hwmon(device: Path) -> tuple[float | None, float | None]:
    """扫描 card 的 hwmon 目录，返回 (tempC, powerW)。"""
    temp = None
    power = None
    for hwmon in sorted(device.glob("hwmon/hwmon*")):
        if temp is None:
            raw = _read_int(hwmon / "temp1_input")
            if raw is not None:
                temp = raw / 1000.0
        if power is None:
            raw = _read_int(hwmon / "power1_average") or _read_int(hwmon / "power1_input")
            if raw is not None:
                power = raw / 1_000_000.0
    return temp, power


def _thermal_temp(sysfs_root: str) -> float | None:
    """thermal zone 回退：优先 type 含 amdgpu/gpu。"""
    base = Path(sysfs_root, "class/thermal")
    if not base.is_dir():
        return None
    fallback = None
    for zone in sorted(base.glob("thermal_zone*")):
        raw = _read_int(zone / "temp")
        if raw is None:
            continue
        value = raw / 1000.0
        try:
            ztype = (zone / "type").read_text(encoding="utf-8").strip().lower()
        except Exception:  # noqa: BLE001
            ztype = ""
        if "amdgpu" in ztype or "gpu" in ztype:
            return value
        if fallback is None:
            fallback = value
    return fallback


def collect_amd(settings: "NodeAgentSettings") -> list[dict[str, Any]]:
    """采集 AMD GPU：动态 hwmon（temp/power）+ thermal 回退 + 名称（宿主传入）。"""
    root = settings.sysfs_drm_root
    gpus: list[dict[str, Any]] = []
    for card in sorted(Path(root).glob("card[0-9]*/device")):
        total = _read_int(card / "mem_info_vram_total")
        if total is None:
            continue
        used = _read_int(card / "mem_info_vram_used") or 0
        name = settings.gpu_name
        if not name:
            try:
                name = (card / "product_name").read_text(encoding="utf-8").strip()
            except Exception:  # noqa: BLE001
                name = ""
        if not name:
            name = "AMD GPU"
        temp, power = _scan_hwmon(card)
        if temp is None:
            temp = _thermal_temp(settings.sysfs_root)
        gpus.append({
            "index": len(gpus),
            "vendor": "amd",
            "name": name,
            "driverVersion": None,
            "memoryTotalBytes": total,
            "memoryUsedBytes": used,
            "utilPercent": _read_int(card / "gpu_busy_percent"),
            "tempC": temp,
            "powerW": power,
            "uuid": None,
            "rocmVersion": _rocm_version(),
            "cudaVersion": None,
            "unifiedMemory": False,
        })
    return gpus


def collect_generic(settings: "NodeAgentSettings", vendor: str) -> list[dict[str, Any]]:
    """通用 GPU（Intel/其他）：型号 + 尽力温度/利用率/显存（缺失置空）。"""
    gpus: list[dict[str, Any]] = []
    for card in sorted(Path(settings.sysfs_drm_root).glob("card[0-9]*/device")):
        name = settings.gpu_name
        if not name:
            try:
                name = (card / "product_name").read_text(encoding="utf-8").strip()
            except Exception:  # noqa: BLE001
                name = ""
        if not name:
            name = f"{vendor} GPU"
        temp, power = _scan_hwmon(card)
        if temp is None:
            temp = _thermal_temp(settings.sysfs_root)
        total = _read_int(card / "mem_info_vram_total")
        used = _read_int(card / "mem_info_vram_used")
        gpus.append({
            "index": len(gpus), "vendor": vendor, "name": name, "driverVersion": None,
            "uuid": None, "memoryTotalBytes": total, "memoryUsedBytes": used,
            "utilPercent": _read_int(card / "gpu_busy_percent"), "tempC": temp,
            "powerW": power, "pids": [], "rocmVersion": None, "cudaVersion": None, "unifiedMemory": False,
        })
    if not gpus and settings.gpu_name:
        gpus = [{
            "index": 0, "vendor": vendor, "name": settings.gpu_name, "driverVersion": None,
            "uuid": None, "memoryTotalBytes": None, "memoryUsedBytes": None,
            "utilPercent": None, "tempC": None, "powerW": None,
            "rocmVersion": None, "cudaVersion": None, "unifiedMemory": False,
        }]
    return gpus


def _davinci_devices() -> list[Path]:
    """昇腾 NPU 设备节点 /dev/davinci*。"""
    try:
        return sorted(Path("/dev").glob("davinci[0-9]*"))
    except Exception:  # noqa: BLE001
        return []


def _cann_version() -> str | None:
    """昇腾 CANN 版本（读取工具链 version 文件）。"""
    import re  # 局部导入，避免污染模块级
    candidates = [
        "/usr/local/Ascend/ascend-toolkit/latest/version.cfg",
        "/usr/local/Ascend/ascend-toolkit/latest/version.info",
        "/usr/local/Ascend/latest/version.cfg",
    ]
    for path in candidates:
        try:
            text = Path(path).read_text(encoding="utf-8", errors="ignore")
        except Exception:  # noqa: BLE001
            continue
        m = re.search(r"(?:version|Version)\s*[=:]\s*([0-9][0-9A-Za-z.\-]+)", text)
        if m:
            return m.group(1)
    return None


def collect_ascend(settings: "NodeAgentSettings") -> list[dict[str, Any]]:
    """采集昇腾 NPU：设备数 + 名称 + CANN 版本（无 npu-smi 时回退设备节点）。"""
    cann = _cann_version()
    name = settings.gpu_name or "Ascend NPU"
    devs = _davinci_devices()
    gpus: list[dict[str, Any]] = []
    for i, dev in enumerate(devs):
        gpus.append({
            "index": i, "vendor": "huawei", "name": name, "driverVersion": cann,
            "uuid": dev.name, "memoryTotalBytes": None, "memoryUsedBytes": None,
            "utilPercent": None, "tempC": None, "powerW": None, "pids": [],
            "rocmVersion": None, "cudaVersion": None, "unifiedMemory": False,
        })
    if not gpus and (settings.gpu_name or shutil.which("npu-smi")):
        gpus = [{
            "index": 0, "vendor": "huawei", "name": name, "driverVersion": cann,
            "uuid": None, "memoryTotalBytes": None, "memoryUsedBytes": None,
            "utilPercent": None, "tempC": None, "powerW": None, "pids": [],
            "rocmVersion": None, "cudaVersion": None, "unifiedMemory": False,
        }]
    return gpus


def _mem_total() -> int | None:
    try:
        for line in Path("/proc/meminfo").read_text(encoding="utf-8").splitlines():
            if line.startswith("MemTotal:"):
                return int(line.split()[1]) * 1024
    except Exception:  # noqa: BLE001
        pass
    return None


def collect_env(settings: NodeAgentSettings) -> dict[str, Any]:
    """采集完整环境快照。"""
    vendor = detect_vendor(settings)
    if vendor == "nvidia" and is_tegra(settings):
        gpus = [collect_jetson(settings)]
    elif vendor == "nvidia":
        gpus = collect_nvidia()
    elif vendor == "amd":
        gpus = collect_amd(settings)
    elif vendor == "huawei":
        gpus = collect_ascend(settings)
    elif vendor == "intel":
        gpus = collect_generic(settings, "intel")
    else:
        gpus = []
    if not gpus and settings.gpu_name:
        # Windows AMD/Intel 等：仅型号（无指标）
        gpus = [{
            "index": 0, "vendor": settings.vendor or "other", "name": settings.gpu_name,
            "driverVersion": None, "uuid": None, "memoryTotalBytes": None,
            "memoryUsedBytes": None, "utilPercent": None, "tempC": None, "powerW": None, "pids": [],
            "rocmVersion": None, "cudaVersion": None, "unifiedMemory": False,
        }]
    try:
        usage = shutil.disk_usage("/")
        disk_total, disk_free = usage.total, usage.free
    except Exception:  # noqa: BLE001
        disk_total, disk_free = None, None
    mem_total = _mem_total()
    mem_free = None
    try:
        mem_free = int(Path("/proc/meminfo").read_text(encoding="utf-8").split("MemAvailable:")[1].split()[0]) * 1024
    except Exception:  # noqa: BLE001
        pass
    # 宿主覆盖（install 脚本传入更准确）
    if settings.disk_total_bytes:
        disk_total = settings.disk_total_bytes
    if settings.disk_free_bytes:
        disk_free = settings.disk_free_bytes
    if settings.mem_total_bytes:
        mem_total = settings.mem_total_bytes
    if settings.mem_free_bytes:
        mem_free = settings.mem_free_bytes
    gtt_total = _drm_first(settings, "mem_info_gtt_total") if vendor == "amd" else None
    gtt_used = _drm_first(settings, "mem_info_gtt_used") if vendor == "amd" else None
    return {
        "gpus": gpus,
        "gttTotalBytes": gtt_total,
        "gttUsedBytes": gtt_used,
        "driverVersion": gpus[0]["driverVersion"] if gpus else None,
        "rocmVersion": next((g["rocmVersion"] for g in gpus if g.get("rocmVersion")), None),
        "cudaVersion": next((g["cudaVersion"] for g in gpus if g.get("cudaVersion")), None),
        "cannVersion": next((g.get("driverVersion") for g in gpus
                             if g.get("vendor") == "huawei" and g.get("driverVersion")), None),
        "pythonVersion": platform.python_version(),
        "os": settings.os_name or distro_name() or platform.system(),
        "kernel": platform.release(),
        "cpuCores": settings.cpu_cores or cpu_cores(),
        "cpuModel": settings.cpu_model or cpu_model(),
        "diskTotalBytes": disk_total,
        "diskFreeBytes": disk_free,
        "memTotalBytes": mem_total,
        "memFreeBytes": mem_free,
        "dockerVersion": _docker_version(),
        "arch": platform.machine(),
    }


def host_ip() -> str | None:
    """探测本机 IP（容器内可能为容器 IP；生产由 MAAS_IP_ADDRESS 覆盖）。"""
    out = _run(["hostname", "-I"])
    if out:
        first = out.split()[0]
        if first and not first.startswith("127."):
            return first
    try:
        return socket.gethostbyname(socket.gethostname())
    except Exception:  # noqa: BLE001
        return None


def distro_name() -> str | None:
    """发行版名称：优先宿主 /host-etc/os-release，其次 /etc/os-release。"""
    for path in ("/host-etc/os-release", "/etc/os-release"):
        try:
            for line in Path(path).read_text(encoding="utf-8").splitlines():
                if line.startswith("PRETTY_NAME="):
                    return line.split("=", 1)[1].strip().strip('"')
        except Exception:  # noqa: BLE001
            continue
    return None


def cpu_model() -> str | None:
    """CPU 型号：/proc/cpuinfo(model name/Processor/Hardware) 或 platform。"""
    try:
        for line in Path("/proc/cpuinfo").read_text(encoding="utf-8", errors="replace").splitlines():
            for key in ("model name", "Processor", "Hardware", "cpu model"):
                if line.lower().startswith(key.lower()):
                    value = line.split(":", 1)[1].strip()
                    if value:
                        return value
    except Exception:  # noqa: BLE001
        pass
    return platform.processor() or platform.machine()


def cpu_cores() -> int | None:
    try:
        return os.cpu_count()
    except Exception:  # noqa: BLE001
        return None


def _docker_version() -> str | None:
    # 优先 Docker SDK（node-agent 已挂 docker.sock），回退 CLI
    try:
        import docker  # noqa: PLC0415
        return docker.from_env().version().get("Version")
    except Exception:  # noqa: BLE001
        out = _run(["docker", "--version"])
        return out.split()[-1] if out else None


def node_identity(settings: NodeAgentSettings) -> str:
    """节点 ID：显式 MAAS_NODE_ID 优先，否则 hash(machine-id + 主 GPU uuid)。"""
    if settings.node_id:
        return settings.node_id
    import hashlib
    machine = ""
    try:
        machine = Path("/etc/machine-id").read_text(encoding="utf-8").strip()
    except Exception:  # noqa: BLE001
        machine = socket.gethostname()
    env = collect_env(settings)
    gpu_uuid = env["gpus"][0]["uuid"] if env["gpus"] and env["gpus"][0].get("uuid") else ""
    return hashlib.sha256(f"{machine}{gpu_uuid}".encode()).hexdigest()[:12]


def hostname(settings: NodeAgentSettings) -> str:
    """节点名：MAAS_NODE_NAME > 宿主 /etc/hostname（挂载）> HOSTNAME > 容器 hostname。"""
    if settings.node_name:
        return settings.node_name
    for path in ("/host-etc/hostname", "/etc/hostname"):
        try:
            value = Path(path).read_text(encoding="utf-8").strip()
            if value:
                return value
        except Exception:  # noqa: BLE001
            continue
    return os.environ.get("HOSTNAME") or socket.gethostname()


# ---------------------------------------------------------------------------
# 硬件能力（hardware-capability，P1）
# 说明：输出对齐 docs/protocol/runtime/hardware-capability.schema.json；仅上报事实，不做推荐。
# ---------------------------------------------------------------------------

def _read_text(path: str) -> str | None:
    """读取文本文件，失败返回 None（仅用于 sysfs 探测）。"""
    try:
        return Path(path).read_text(encoding="utf-8", errors="ignore").strip()
    except Exception:  # noqa: BLE001
        return None


def _drm_first(settings: NodeAgentSettings, name: str) -> int | None:
    """读取第一张 DRM 卡 device/<name> 的整数值（如 mem_info_gtt_total）。"""
    base = f"{settings.sysfs_root}/class/drm"
    try:
        for card in sorted(Path(base).glob("card[0-9]*")):
            raw = _read_text(str(card / "device" / name))
            if raw:
                try:
                    return int(raw)
                except ValueError:
                    return None
    except Exception:  # noqa: BLE001
        return None
    return None


def _amd_gfx_arch(settings: NodeAgentSettings) -> str | None:
    """从 KFD topology 推导 AMD gfx 架构（如 gfx1151 / gfx90a）。"""
    base = f"{settings.sysfs_root}/class/kfd/kfd/topology/nodes"
    try:
        nodes = sorted(Path(base).iterdir())
    except Exception:  # noqa: BLE001
        return None
    for node in nodes:
        raw = _read_text(str(node / "properties"))
        if not raw:
            continue
        val = None
        for line in raw.splitlines():
            if line.startswith("gfx_target_version"):
                val = line.split()[-1]
                break
        if not val or val in ("0",):
            continue
        try:
            v = int(val)
        except ValueError:
            continue
        if v <= 0:
            continue
        major, minor, step = v // 10000, (v // 100) % 100, v % 100
        step_map = {10: "a", 11: "b", 12: "c", 13: "d", 14: "e", 15: "f"}
        return f"gfx{major}{minor}{step_map.get(step, str(step))}"
    return None


def _cpu_features() -> list[str]:
    """读取 CPU 指令集特性（/proc/cpuinfo 的 flags/Features）。"""
    try:
        for line in Path("/proc/cpuinfo").read_text(encoding="utf-8", errors="ignore").splitlines():
            if line.startswith(("flags", "Features")):
                return line.split(":", 1)[1].split() if ":" in line else []
    except Exception:  # noqa: BLE001
        pass
    return []


def _device_nodes(vendor: str) -> list[str]:
    """加速器设备节点（NVIDIA 走 --gpus/CDI，不列举）。"""
    if vendor == "nvidia":
        return []
    nodes = [p for p in ("/dev/kfd", "/dev/dri/renderD128") if Path(p).exists()]
    return nodes


def _container_tool_ready(vendor: str) -> bool:
    """容器工具链是否就绪（尽力判断）。"""
    if vendor == "nvidia":
        return bool(shutil.which("nvidia-smi"))
    if vendor in ("amd", "intel"):
        return Path("/dev/dri").exists()
    return False


def collect_capability(settings: NodeAgentSettings, env: dict[str, Any] | None = None) -> dict[str, Any]:
    """采集硬件能力快照（对齐 hardware-capability schema v1）。"""
    env = env if env is not None else collect_env(settings)
    vendor = detect_vendor(settings)
    machine = platform.machine()
    gpus = env.get("gpus") or []

    host = {
        "os": env.get("os") or platform.system(),
        "kernel": env.get("kernel"),
        "arch": machine,
        "container_runtime": "docker" if (Path("/var/run/docker.sock").exists() or shutil.which("docker")) else "unknown",
        "container_runtime_version": env.get("dockerVersion"),
        "cdi_supported": False,
        "numa_nodes": None,
    }
    cpu = {
        "model": env.get("cpuModel"),
        "arch": machine,
        "cores_physical": None,
        "cores_logical": env.get("cpuCores") or os.cpu_count(),
        "memory_total_bytes": env.get("memTotalBytes"),
        "memory_free_bytes": env.get("memFreeBytes"),
        "features": _cpu_features(),
    }

    amd_arch = _amd_gfx_arch(settings) if vendor == "amd" else None
    gtt_total = _drm_first(settings, "mem_info_gtt_total") if vendor == "amd" else None
    gtt_used = _drm_first(settings, "mem_info_gtt_used") if vendor == "amd" else None
    gtt_free = (gtt_total - gtt_used) if (gtt_total is not None and gtt_used is not None) else None
    # AMD APU/统一内存判定：存在 GTT 且"显存"规模接近系统内存（UMA）
    env_mem_total = env.get("memTotalBytes")

    accelerators: list[dict[str, Any]] = []
    for g in gpus:
        gv = g.get("vendor") or vendor
        total = g.get("memoryTotalBytes")
        used = g.get("memoryUsedBytes")
        acc: dict[str, Any] = {
            "id": g.get("uuid"),
            "vendor": gv if gv in ("nvidia", "amd", "intel", "ascend", "apple", "cpu") else "cpu",
            "model": g.get("name"),
            "arch": amd_arch if gv == "amd" else (str(g.get("cudaVersion") or "unknown") if gv == "nvidia" else "unknown"),
            "driver_version": g.get("driverVersion"),
            "unified_memory": bool(
                g.get("unifiedMemory") or settings.jetson
                or (gv == "amd" and gtt_total is not None and total and env_mem_total
                    and total >= 0.5 * env_mem_total)
            ),
            "memory_total_bytes": total,
            "memory_free_bytes": (total - used) if (total is not None and used is not None) else None,
            "gtt_total_bytes": gtt_total if gv == "amd" else None,
            "gtt_free_bytes": gtt_free if gv == "amd" else None,
            "num_devices": 1,
            "devices": _device_nodes(gv),
            "kernel_module_loaded": None,
            "container_tool_ready": _container_tool_ready(gv),
        }
        if gv == "nvidia" and g.get("cudaVersion"):
            acc["compute_capability"] = None
        accelerators.append({k: v for k, v in acc.items() if v is not None})

    runtime: dict[str, Any] = {}
    if env.get("dockerVersion"):
        runtime["docker"] = {"version": env.get("dockerVersion")}

    return {
        "schema_version": "1",
        "observed_at": _dt.datetime.now(_dt.timezone.utc).astimezone().isoformat(),
        "host": {k: v for k, v in host.items() if v is not None},
        "cpu": {k: v for k, v in cpu.items() if v is not None},
        "accelerators": accelerators,
        "runtime": runtime,
    }
