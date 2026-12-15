#!/usr/bin/env bash
# =============================================================
# check-python-memory.sh —— Python 运行时内存基线校验
# 用法：bash deploy/scripts/check-python-memory.sh
# 校验 worker 内存上限、idle TTL 与 no-swap 配置。
# =============================================================
set -euo pipefail
cd "$(dirname "$0")/../.."

python3 - <<'PY'
import re
import sys
from pathlib import Path

import yaml

ROOT = Path(".")
fail = []

COMPOSE_EXPECTED = {
    "deploy/docker-compose/compose/runtime.yml": {
        "model-puller": "2g",
        "model-ollama-worker": "2g",
        "node-agent": "512m",
        "dataset-importer": "1g",
        "dataset-scanner": "1g",
        "dataset-transformer": "1g",
        "dataset-indexer": "1g",
        "imagegen-worker": "32g",
        "model-scanner": "8g",
    },
    "deploy/docker-compose/compose/apps/speech-runtime.yml": {
        "speech-asr-worker": "6g",
        "speech-tts-worker": "3g",
    },
    "deploy/docker-compose/compose/apps/translation.yml": {
        "translation-service": "6g",
    },
}
HELM_EXPECTED = {
    "model-puller": "2Gi",
    "model-ollama-worker": "2Gi",
    "imagegen-worker": "32Gi",
}


def norm(value):
    text = str(value or "").strip().lower()
    if text.startswith("${") and ":-" in text:
        text = text.rsplit(":-", 1)[1].rstrip("}")
    match = re.fullmatch(r"([0-9]+)([gmi]+)", text)
    if not match:
        return None
    number, unit = int(match.group(1)), match.group(2)
    if unit.startswith("g"):
        return number
    if unit.startswith("m"):
        return number / 1024
    return None


for file_name, expected in COMPOSE_EXPECTED.items():
    path = ROOT / file_name
    if not path.exists():
        fail.append(f"缺少 {file_name}")
        continue
    services = (yaml.safe_load(path.read_text(encoding="utf-8")) or {}).get("services") or {}
    for name, limit in expected.items():
        svc = services.get(name)
        if not isinstance(svc, dict):
            fail.append(f"{file_name}: 缺少服务 {name}")
            continue
        if norm(svc.get("mem_limit")) != norm(limit):
            fail.append(f"{file_name}: {name} mem_limit={svc.get('mem_limit')}，期望 {limit}")
        if norm(svc.get("memswap_limit")) != norm(limit):
            fail.append(f"{file_name}: {name} memswap_limit={svc.get('memswap_limit')}，期望 {limit}")

runtime_yml = (ROOT / "deploy/docker-compose/compose/runtime.yml").read_text(encoding="utf-8")
if "MAAS_IMAGEGEN_IDLE_TTL_S: ${IMAGEGEN_IDLE_TTL_S:-180}" not in runtime_yml:
    fail.append("runtime.yml: imagegen idle TTL 期望 180")

values = yaml.safe_load((ROOT / "deploy/helm/maas/values.yaml").read_text(encoding="utf-8")) or {}
workloads = ((values.get("runtime") or {}).get("workloads") or {})
for name, limit in HELM_EXPECTED.items():
    svc = workloads.get(name) or {}
    actual = ((svc.get("resources") or {}).get("limits") or {}).get("memory")
    if actual != limit:
        fail.append(f"Helm values: {name} memory={actual}，期望 {limit}")
if ((workloads.get("imagegen-worker") or {}).get("env") or {}).get("MAAS_IMAGEGEN_IDLE_TTL_S") != "180":
    fail.append("Helm values: imagegen TTL 期望 180")

if fail:
    for item in fail:
        print(f"[FAIL] {item}")
    sys.exit(1)
print("[check-python-memory] OK")
PY
