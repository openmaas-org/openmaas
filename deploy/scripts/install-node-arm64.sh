#!/usr/bin/env bash
# =============================================================
# install-node-arm64.sh —— ARM64(aarch64) 计算节点接入（node-agent）
# 本脚本是 install-node-agent.sh 的 arm64 友好封装：
#   1) 校验 CPU 架构为 aarch64/arm64；2) 校验 Docker；3) 预检控制面/registry；4) 调用官方脚本接入。
# 用法：
#   bash install-node-arm64.sh --control maas.example.com:18080 --join <接入码> [--yes]
#   或 bash install-node-arm64.sh --control maas.example.com:18080 --token <bootstrap> [--registry registry.example.com:15000]
# 提示：控制面侧如需拉取 arm64 基础镜像，设置 MAAS_IMAGE_PULL_PLATFORMS=linux/arm64/v8（或含双架构）。
# =============================================================
set -euo pipefail
trap 'echo "[error] install-node-arm64 在第 ${LINENO} 行失败（退出码 $?）" >&2' ERR

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
CONTROL_HOST="${MAAS_CONTROL_HOST:-}"
REGISTRY="${MAAS_REGISTRY:-}"
SCHEME="${MAAS_REGISTRY_SCHEME:-http}"
TOKEN="${MAAS_BOOTSTRAP_TOKEN:-}"
JOIN=""
PASS_ARGS=()

while [[ $# -gt 0 ]]; do
  case "$1" in
    --control) CONTROL_HOST="$2"; shift 2;;
    --registry) REGISTRY="$2"; shift 2;;
    --scheme) SCHEME="$2"; shift 2;;
    --token) TOKEN="$2"; shift 2;;
    --join) JOIN="$2"; shift 2;;
    --name) PASS_ARGS+=("--name" "$2"); shift 2;;
    --yes) PASS_ARGS+=("--yes"); shift;;
    --dry-run) PASS_ARGS+=("--dry-run"); shift;;
    *) echo "unknown arg: $1"; exit 1;;
  esac
done

# 1) 架构校验
ARCH="$(uname -m)"
case "$ARCH" in
  aarch64|arm64) echo "[arm64] 架构 $ARCH 确认";;
  *) echo "[error] 本脚本用于 ARM64(aarch64) 节点，当前为 $ARCH"; exit 1;;
esac

# 2) Docker 校验
command -v docker >/dev/null 2>&1 || { echo "[error] 未安装 Docker：https://docs.docker.com/engine/install/"; exit 1; }
docker info >/dev/null 2>&1 || { echo "[error] Docker 未运行（systemctl start docker）"; exit 1; }

[[ -n "$CONTROL_HOST" ]] || { echo "[error] 缺少 --control <控制面IP:18080>"; exit 1; }
CONTROL_HOST="${CONTROL_HOST#http://}"; CONTROL_HOST="${CONTROL_HOST#https://}"
CONTROL_ONLY="${CONTROL_HOST%%:*}"
[[ -z "$REGISTRY" ]] && REGISTRY="${CONTROL_ONLY}:15000"

# 3) 可达性预检
curl -fsS -m 5 "http://${CONTROL_HOST}/actuator/health" >/dev/null 2>&1 \
  || { echo "[error] 控制面不可达：http://${CONTROL_HOST}"; exit 1; }
curl -fsS -m 5 "http://${REGISTRY}/v2/" >/dev/null 2>&1 \
  || echo "[warn] registry 暂不可达：${SCHEME}://${REGISTRY}（node-agent 拉取组件镜像可能失败）"

echo "[arm64] 控制面=$CONTROL_HOST registry=$REGISTRY scheme=$SCHEME join=${JOIN:-none}"

# 4) 调用官方接入脚本（优先本地同目录，否则从控制面下载）
export MAAS_CONTROL_HOST="$CONTROL_HOST" MAAS_REGISTRY="$REGISTRY" MAAS_REGISTRY_SCHEME="$SCHEME"
[[ -n "$TOKEN" ]] && export MAAS_BOOTSTRAP_TOKEN="$TOKEN"
EXTRA=(${PASS_ARGS[@]+"${PASS_ARGS[@]}"})

BASE="http://${CONTROL_HOST}/api/v1/nodes/install-script"
if [[ -n "$JOIN" ]]; then
  echo "[arm64] 从控制面下载（携带接入码）"
  curl -fsSL "${BASE}/install-node-agent.sh?join=${JOIN}" \
    | MAAS_SCRIPT_BASE_URL="$BASE" MAAS_CONTROL_HOST="$CONTROL_HOST" MAAS_REGISTRY="$REGISTRY" \
      MAAS_REGISTRY_SCHEME="$SCHEME" bash -s -- ${EXTRA[@]+"${EXTRA[@]}"}
elif [[ -f "$SCRIPT_DIR/install-node-agent.sh" ]]; then
  echo "[arm64] 使用本地脚本 install-node-agent.sh"
  bash "$SCRIPT_DIR/install-node-agent.sh" --control "$CONTROL_HOST" --registry "$REGISTRY" \
    ${TOKEN:+--token "$TOKEN"} ${EXTRA[@]+"${EXTRA[@]}"}
else
  echo "[arm64] 从控制面下载 install-node-agent.sh"
  curl -fsSL "${BASE}/install-node-agent.sh" \
    | MAAS_SCRIPT_BASE_URL="$BASE" MAAS_CONTROL_HOST="$CONTROL_HOST" MAAS_REGISTRY="$REGISTRY" \
      MAAS_REGISTRY_SCHEME="$SCHEME" MAAS_BOOTSTRAP_TOKEN="$TOKEN" bash -s -- ${EXTRA[@]+"${EXTRA[@]}"}
fi

echo "[arm64] 完成。请在控制面「计算节点」确认节点上线（架构 arm64）。"
