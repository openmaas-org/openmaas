#!/usr/bin/env bash
# =============================================================
# check-java-memory.sh —— Java 微服务内存基线校验
# 用法：bash deploy/scripts/check-java-memory.sh
# 校验 Compose / Helm 的 JVM 参数、容器内存上限和服务分档。
# =============================================================
set -euo pipefail
cd "$(dirname "$0")/../.."

python3 - <<'PY'
import re
import sys
from pathlib import Path

import yaml

ROOT = Path(".")
REQUIRED = (
    "InitialRAMPercentage=5",
    "MaxHeapFreeRatio=40",
    "MinHeapFreeRatio=10",
    "G1PeriodicGCInterval=300000",
    "G1PeriodicGCInvokesConcurrent",
    "ExitOnOutOfMemoryError",
)
COMPOSE_FILES = {
    "deploy/docker-compose/compose/management.yml": {
        "model-service": ("3g", "60"),
        "dataset-service": ("4g", "60"),
        "training-service": ("4g", "60"),
        "image-service": ("4g", "60"),
        "artifact-service": ("2g", "50"),
        "file-service": ("1g", "50"),
        "serving-service": ("5g", "60"),
        "eval-service": ("1g", "50"),
        "compress-service": ("2g", "50"),
        "scheduler-service": ("2g", "50"),
        "assistant-service": ("1g", "50"),
        "admin-service": ("2g", "50"),
        "node-service": ("3g", "50"),
        "maas-gateway": ("2g", "50"),
    },
    "deploy/docker-compose/compose/apps/chat-management.yml": {
        "chat-service": ("1g", "50"),
    },
    "deploy/docker-compose/compose/apps/speech-management.yml": {
        "speech-service": ("1g", "50"),
    },
}
HELM_MEMORY = {
    "gateway": "2Gi",
    "model-service": "3Gi",
    "dataset-service": "4Gi",
    "training-service": "4Gi",
    "image-service": "4Gi",
    "artifact-service": "2Gi",
    "file-service": "1Gi",
    "serving-service": "5Gi",
    "eval-service": "1Gi",
    "compress-service": "2Gi",
    "scheduler-service": "2Gi",
    "assistant-service": "1Gi",
    "admin-service": "2Gi",
    "node-service": "3Gi",
}
HELM_60 = {"model-service", "dataset-service", "training-service", "serving-service", "image-service"}
fail = []


def norm_mem(value):
    text = str(value or "").strip().lower()
    match = re.fullmatch(r"([0-9]+)([gmi]+)", text)
    if not match:
        return None
    number, unit = int(match.group(1)), match.group(2)
    if unit.startswith("g"):
        return number
    if unit.startswith("m"):
        return number / 1024
    return None


def check_opts(scope, name, opts, max_pct):
    if not opts:
        fail.append(f"{scope}: {name} 缺少 JAVA_TOOL_OPTIONS")
        return
    for token in REQUIRED:
        if token not in opts:
            fail.append(f"{scope}: {name} 缺少 {token}")
    if f"MaxRAMPercentage={max_pct}" not in opts:
        fail.append(f"{scope}: {name} 期望 MaxRAMPercentage={max_pct}")


for file_name, expected in COMPOSE_FILES.items():
    path = ROOT / file_name
    if not path.exists():
        fail.append(f"缺少 {file_name}")
        continue
    data = yaml.safe_load(path.read_text(encoding="utf-8")) or {}
    services = data.get("services") or {}
    for name, (mem, pct) in expected.items():
        svc = services.get(name)
        if not isinstance(svc, dict):
            fail.append(f"{file_name}: 缺少服务 {name}")
            continue
        if norm_mem(svc.get("mem_limit")) != norm_mem(mem):
            fail.append(f"{file_name}: {name} mem_limit={svc.get('mem_limit')}，期望 {mem}")
        if norm_mem(svc.get("memswap_limit")) != norm_mem(mem):
            fail.append(f"{file_name}: {name} memswap_limit={svc.get('memswap_limit')}，期望 {mem}")
        check_opts(file_name, name, (svc.get("environment") or {}).get("JAVA_TOOL_OPTIONS"), pct)

# Helm 全局 JVM 基线
configmap = (ROOT / "deploy/helm/maas/templates/configmap.yaml").read_text(encoding="utf-8")
for token in REQUIRED:
    if token not in configmap:
        fail.append(f"Helm configmap 缺少 {token}")
if "MaxRAMPercentage=50" not in configmap:
    fail.append("Helm configmap 期望 MaxRAMPercentage=50")

values = yaml.safe_load((ROOT / "deploy/helm/maas/values.yaml").read_text(encoding="utf-8")) or {}
control = values.get("controlPlane") or {}
for name, mem in HELM_MEMORY.items():
    svc = (control.get("services") or {}).get(name) or {}
    actual = ((svc.get("resources") or {}).get("limits") or {}).get("memory")
    if actual != mem:
        fail.append(f"Helm values: {name} memory={actual}，期望 {mem}")
    opts = (svc.get("env") or {}).get("JAVA_TOOL_OPTIONS")
    if name in HELM_60:
        check_opts("Helm values", name, opts, "60")
    elif opts:
        check_opts("Helm values", name, opts, "60" if "MaxRAMPercentage=60" in opts else "50")
for name in ("chat", "speech"):
    app = (values.get("appPlane") or {}).get(name) or {}
    actual = ((app.get("resources") or {}).get("limits") or {}).get("memory")
    if actual != "1Gi":
        fail.append(f"Helm appPlane: {name} memory={actual}，期望 1Gi")

# Compose 覆盖层不能把 serving 降回 3G
overlay = (ROOT / "deploy/docker-compose/docker-compose.resource-governance.yml").read_text(encoding="utf-8")
serving_block = re.search(r"^  serving-service:\n(.*?)(?=^  \S|\Z)", overlay, re.S | re.M)
if not serving_block or "mem_limit: 5g" not in serving_block.group(1):
    fail.append("resource-governance: serving-service 必须保留 5g")

if fail:
    for item in fail:
        print(f"[FAIL] {item}")
    sys.exit(1)
print("[check-java-memory] OK")
PY
