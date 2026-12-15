#!/usr/bin/env bash
# 校验安装脚本中“禁止硬编码 node-agent 版本”。
#
# 唯一事实源：控制面 `maas.node.agent-image`（env `MAAS_AGENT_IMAGE`），
# 经 join 命令注入脚本变量 `INJECTED_AGENT_IMAGE`/`INJECTED_AGENT_VERSION`；
# 脚本可被 env/参数覆盖，但**不得内置任何具体 tag**（如 node-agent:0.1.0）。
#
# 用法：bash deploy/scripts/check-agent-version.sh
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
hits="$(grep -rnE 'node-agent:[0-9]+\.[0-9]+' "$ROOT/deploy/scripts" 2>/dev/null \
  | grep -vE 'INJECTED_AGENT|MAAS_AGENT_VERSION|check-agent-version.sh' || true)"

if [[ -n "$hits" ]]; then
  echo "[check-agent-version] 发现硬编码 node-agent 版本（应改为注入变量）：" >&2
  printf '%s\n' "$hits" >&2
  exit 1
fi
echo "[check-agent-version] OK（无硬编码 node-agent 版本）"
