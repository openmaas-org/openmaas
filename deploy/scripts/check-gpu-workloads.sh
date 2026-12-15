#!/usr/bin/env bash
# =============================================================
# check-gpu-workloads.sh —— GPU workload 租约接入守卫
#
# 目的：新增带 /dev/kfd、/dev/dri 或 DeviceRequests 的 compose 服务时，
# 必须登记到 GPU_WORKLOADS；已接入服务必须能在源码中找到 GpuLeaseClient。
# 用法：bash deploy/scripts/check-gpu-workloads.sh
# =============================================================
set -euo pipefail
cd "$(dirname "$0")/../.."

python3 - <<'PY'
import sys
from pathlib import Path

import yaml

ROOT = Path(".")
COMPOSE_ROOT = ROOT / "deploy/docker-compose"

# status:
#   integrated = 直接接入 GPU Lease
#   covered    = 由另一个已接入服务代为持有租约
#   pending    = 已知未接入，必须在 target 阶段完成
WORKLOADS = {
    "imagegen-worker": {
        "status": "integrated",
        "source": "runtimes/imagegen-worker/src/imagegen_worker/handler.py",
        "env": "MAAS_IMAGEGEN_GPU_LEASE_ENABLED",
    },
    "translation-llm-worker": {
        "status": "integrated",
        "source": "runtimes/translation-llm-worker/src/translation_llm_worker/main.py",
        "env": "TRANSLATION_LLM_GPU_LEASE_ENABLED",
    },
    "speech-asr-worker": {
        "status": "integrated",
        "source": "runtimes/speech-asr-worker/src/speech_asr_worker/main.py",
        "env": "SPEECH_ASR_GPU_LEASE_ENABLED",
    },
    "model-inference-worker": {
        "status": "integrated",
        "source": "runtimes/inference-worker/src/inference_worker/handler.py",
        "env": "MAAS_GPU_LEASE_ENABLED",
    },
    "model-inference-worker-2": {
        "status": "integrated",
        "source": "runtimes/inference-worker/src/inference_worker/handler.py",
        "env": "MAAS_GPU_LEASE_ENABLED",
    },
    "model-ollama-worker": {
        "status": "integrated",
        "source": "runtimes/model-ollama-worker/src/model_ollama_worker/handler.py",
        "env": "MAAS_GPU_LEASE_ENABLED",
    },
    "ollama": {
        "status": "covered",
        "coveredBy": "model-ollama-worker",
        "source": "runtimes/model-ollama-worker/src/model_ollama_worker/handler.py",
        "env": "MAAS_GPU_LEASE_ENABLED",
    },
    "model-trainer": {
        "status": "integrated",
        "source": "runtimes/model-trainer/src/model_trainer/server/handler.py",
        "env": "MAAS_GPU_LEASE_ENABLED",
    },
    "model-compressor": {
        "status": "integrated",
        "source": "runtimes/model-compressor/src/model_compressor/handler.py",
        "env": "MAAS_GPU_LEASE_ENABLED",
    },
}

def gpu_services() -> set[str]:
    found: set[str] = set()
    for path in COMPOSE_ROOT.rglob("*.yml"):
        if "docker_data" in path.parts:
            continue
        try:
            data = yaml.safe_load(path.read_text(encoding="utf-8")) or {}
        except Exception as exc:  # noqa: BLE001
            print(f"[FAIL] YAML 解析失败 {path}: {exc}")
            sys.exit(1)
        for name, svc in (data.get("services") or {}).items():
            if not isinstance(svc, dict):
                continue
            devices = svc.get("devices") or []
            has_gpu = any(
                (isinstance(d, str) and (d in ("/dev/kfd", "/dev/dri")
                                         or d.startswith("/dev/dri/")))
                or (isinstance(d, dict)
                    and (d.get("source") in ("/dev/kfd", "/dev/dri")
                         or str(d.get("source", "")).startswith("/dev/dri/")))
                for d in devices
            ) or bool(svc.get("deploy", {}).get("resources", {})
                      .get("reservations", {}).get("devices"))
            if has_gpu:
                found.add(name)
    return found

def has_lease_client(source: str) -> bool:
    path = ROOT / source
    if not path.exists():
        return False
    files = [path] if path.is_file() else list(path.rglob("*.py")) + list(path.rglob("*.java"))
    return any("GpuLeaseClient" in p.read_text(encoding="utf-8", errors="ignore")
               for p in files)


def service_envs() -> dict[str, dict[str, list[str]]]:
    """收集 compose 中每个服务的环境变量候选值（含 overlay 覆盖）。"""
    out: dict[str, dict[str, list[str]]] = {}
    for path in COMPOSE_ROOT.rglob("*.yml"):
        if "docker_data" in path.parts:
            continue
        data = yaml.safe_load(path.read_text(encoding="utf-8")) or {}
        for name, svc in (data.get("services") or {}).items():
            if not isinstance(svc, dict):
                continue
            env = svc.get("environment") or {}
            if isinstance(env, dict):
                items = [(str(k), str(v)) for k, v in env.items()]
            elif isinstance(env, list):
                items = []
                for item in env:
                    key, _, value = str(item).partition("=")
                    items.append((key, value))
            else:
                continue
            for key, value in items:
                out.setdefault(name, {}).setdefault(key, []).append(value.strip())
    return out


def env_disabled(value: str) -> bool:
    """判断 env 默认值是否明确关闭（支持 compose :-false 写法）。"""
    normalized = value.strip().lower()
    return normalized in ("false", "0", "no") or ":-false" in normalized


envs = service_envs()
fail = []
warnings = []
found = gpu_services()
for name in sorted(found):
    spec = WORKLOADS.get(name)
    if spec is None:
        fail.append(f"{name}: 新增 GPU workload 未在 check-gpu-workloads.sh 登记")
        continue
    status = spec.get("status")
    if status in ("integrated", "covered"):
        if not has_lease_client(spec["source"]):
            fail.append(f"{name}: 源码未找到 GpuLeaseClient ({spec['source']})")
        env = spec.get("env")
        if status == "integrated" and env:
            values = envs.get(name, {}).get(env, [])
            if not values:
                fail.append(f"{name}: 未在 compose 中配置 {env}")
            elif all(env_disabled(value) for value in values):
                fail.append(f"{name}: {env} 默认关闭，不能算完成 GPU 租约接入")
    elif status == "pending":
        warnings.append(f"{name}: 待 {spec.get('target')} 接入，{spec.get('reason')}")
    else:
        fail.append(f"{name}: 未知状态 {status}")

for item in warnings:
    print(f"[warn] {item}")
if fail:
    for item in fail:
        print(f"[FAIL] {item}")
    sys.exit(1)
print(f"[check-gpu-workloads] OK: {len(found)} GPU workload(s); "
      f"{sum(1 for n in found if WORKLOADS.get(n, {}).get('status') == 'integrated')} integrated; "
      f"{sum(1 for n in found if WORKLOADS.get(n, {}).get('status') == 'pending')} pending")
PY
