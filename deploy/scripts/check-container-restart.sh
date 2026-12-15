#!/usr/bin/env bash
# =============================================================
# check-container-restart.sh —— 长期运行容器重启策略校验
# 用法：bash deploy/scripts/check-container-restart.sh
# 校验 Compose 服务均配置 restart: unless-stopped/always。
# =============================================================
set -euo pipefail
cd "$(dirname "$0")/../.."

python3 - <<'PY'
import sys
from pathlib import Path

import yaml

FILES = [
    "deploy/docker-compose/docker-compose.yml",
    "deploy/docker-compose/compose/management.yml",
    "deploy/docker-compose/compose/runtime.yml",
    "deploy/docker-compose/compose/apps/chat-management.yml",
    "deploy/docker-compose/compose/apps/speech-management.yml",
    "deploy/docker-compose/compose/apps/speech-runtime.yml",
    "deploy/docker-compose/compose/apps/translation.yml",
]
ALLOWED = {"unless-stopped", "always"}
fail = []
for file_name in FILES:
    path = Path(file_name)
    if not path.exists():
        fail.append(f"缺少 {file_name}")
        continue
    data = yaml.safe_load(path.read_text(encoding="utf-8")) or {}
    services = data.get("services") or {}
    for name, svc in services.items():
        if not isinstance(svc, dict):
            continue
        # 仅检查有镜像/构建定义的实际服务（include 占位/测试锚点跳过）
        if "image" not in svc and "build" not in svc:
            continue
        restart = str(svc.get("restart") or "").strip()
        if restart not in ALLOWED:
            fail.append(f"{file_name}: {name} restart={restart or '未配置'}")
if fail:
    for item in fail:
        print(f"[FAIL] {item}")
    sys.exit(1)
print("[check-container-restart] OK")
PY
