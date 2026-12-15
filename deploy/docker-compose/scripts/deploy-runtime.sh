#!/usr/bin/env bash
# =============================================================
# 部署运行时（Ollama 引擎 + 5 个 Python 运行时）
# 用法：bash scripts/deploy-runtime.sh
# 前置：cp runtime/.env.example runtime/.env 并将 MANAGEMENT_HOST 改为管理节点 IP
# =============================================================
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
RUNTIME_DIR="$SCRIPT_DIR/../runtime"

command -v docker >/dev/null 2>&1 || { echo "[错误] 未安装 Docker"; exit 1; }
docker compose version >/dev/null 2>&1 || { echo "[错误] 需要 Docker Compose v2（docker compose）"; exit 1; }

cd "$RUNTIME_DIR"
if [ ! -f .env ]; then
  echo "[错误] 未找到 runtime/.env"
  echo "       请执行：cp .env.example .env 并设置 MANAGEMENT_HOST 为管理节点 IP"
  exit 1
fi

if grep -qE '^MANAGEMENT_HOST=(192\.168\.1\.100|)$' .env; then
  echo "[警告] MANAGEMENT_HOST 仍为示例/空值，请确认为管理节点实际 IP"
fi

echo "===== GPU 检测 ====="
GPU_MODE=0
COMPOSE_FILES=(-f docker-compose.yml)
if [ -e /dev/kfd ] && [ -e /dev/dri ] && command -v rocm-smi >/dev/null 2>&1; then
  rocm-smi --showproductname 2>/dev/null || true
  GPU_MODE=1
  COMPOSE_FILES=(-f docker-compose.yml -f ../docker-compose.gpu.yml)
  if [ -e /dev/dri/renderD128 ]; then
    RENDER_GID="$(stat -c '%g' /dev/dri/renderD128)"
    export RENDER_GID
  fi
  echo "[OK] 检测到 AMD ROCm GPU；启用 GPU overlay、imagegen profile 与设备透传"
elif command -v nvidia-smi >/dev/null 2>&1; then
  nvidia-smi --query-gpu=name,memory.total --format=csv,noheader
  echo "[警告] 检测到 NVIDIA GPU，但当前仓库未配置 NVIDIA overlay；运行时按 CPU 启动"
else
  echo "[警告] 未检测到 GPU，运行时将以 CPU 模式启动"
fi

echo "===== 启动运行时 ====="
if [ "$GPU_MODE" = "1" ]; then
  docker compose "${COMPOSE_FILES[@]}" --profile imagegen up -d --build
else
  docker compose up -d --build
fi

if [ "$GPU_MODE" = "1" ]; then
  echo "===== imagegen GPU 验证 ====="
  gpu_ok=0
  for _ in $(seq 1 30); do
    if docker exec maas-imagegen-worker sh -lc 'test -e /dev/kfd && test -e /dev/dri' >/dev/null 2>&1 \
      && docker exec maas-imagegen-worker python -c         'import torch,sys; sys.exit(0 if torch.cuda.is_available() else 1)' >/dev/null 2>&1; then
      gpu_ok=1
      break
    fi
    sleep 2
  done
  if [ "$gpu_ok" != "1" ]; then
    echo "[错误] imagegen-worker 未获得可用 GPU"
    echo "       检查 docker-compose.gpu.yml、/dev/kfd、/dev/dri、RENDER_GID"
    exit 1
  fi
  echo "[OK] imagegen-worker GPU 透传与 ROCm torch 可用"
fi

HOST_IP="$(hostname -I 2>/dev/null | awk '{print $1}')"
echo "===== 运行时部署完成 ====="
echo "管理面地址 : $(grep -E '^MANAGEMENT_HOST=' .env | cut -d= -f2)"
echo "推理服务   : http://${HOST_IP:-127.0.0.1}:18000/v1"
echo "提示：分离部署时请在管理面 management/.env 设置 SERVING_ADVERTISE_HOST=${HOST_IP:-<算力节点IP>}"
