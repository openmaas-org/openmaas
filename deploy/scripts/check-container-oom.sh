#!/usr/bin/env bash
# =============================================================
# check-container-oom.sh —— MaaS 容器 OOM/重启巡检
# 用法：bash deploy/scripts/check-container-oom.sh [--fail-on-oom]
# =============================================================
set -euo pipefail
cd "$(dirname "$0")/../.."
FAIL_ON_OOM=0
if [[ "${1:-}" == "--fail-on-oom" ]]; then
  FAIL_ON_OOM=1
fi
python3 - "$FAIL_ON_OOM" <<'PY'
import json
import subprocess
import sys

fail_on_oom = sys.argv[1] == "1"
names = subprocess.check_output(
    ["docker", "ps", "-a", "--format", "{{.Names}}"], text=True
).splitlines()
rows = []
for name in names:
    if not name.startswith("maas-"):
        continue
    try:
        data = json.loads(subprocess.check_output(
            ["docker", "inspect", name], text=True))[0]
    except (subprocess.CalledProcessError, json.JSONDecodeError, IndexError):
        continue
    state = data.get("State") or {}
    host = data.get("HostConfig") or {}
    rows.append((
        name,
        bool(state.get("OOMKilled")),
        int(state.get("RestartCount") or 0),
        state.get("Status") or "unknown",
        (host.get("RestartPolicy") or {}).get("Name") or "no",
    ))

if not rows:
    print("[check-container-oom] no maas containers")
    sys.exit(0)

print(f"{'container':34} {'oom':5} {'restarts':8} {'status':10} policy")
oom = []
for name, killed, restarts, status, policy in rows:
    print(f"{name:34} {str(killed):5} {restarts:<8} {status:10} {policy}")
    if killed:
        oom.append(name)
if oom:
    print(f"[check-container-oom] OOM detected: {', '.join(oom)}")
    if fail_on_oom:
        sys.exit(1)
else:
    print("[check-container-oom] OK")
PY
