#!/usr/bin/env bash
# =============================================================
# verify-core-stack.sh —— WSL/低资源机器的核心栈验证
# 用法：
#   bash deploy/scripts/verify-core-stack.sh
#   bash deploy/scripts/verify-core-stack.sh --build-only
#   bash deploy/scripts/verify-core-stack.sh --no-build
#   bash deploy/scripts/verify-core-stack.sh --down
#   OPENMAAS_ALLOW_LOW_MEMORY=1 bash deploy/scripts/verify-core-stack.sh
# 说明：
#   - 只启动核心管理面，不启动训练/推理/图像/语音/翻译 worker
#   - 默认先构建核心 Java 服务，再启动并检查网关、前端和登录
#   - 8 GB WSL 需要显式允许低内存，否则脚本会提前退出
# =============================================================
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
COMPOSE_DIR="$ROOT/deploy/docker-compose"
ENV_FILE="$COMPOSE_DIR/.env.quickstart"
BUILD_ONLY=false
NO_BUILD=false
DOWN=false
ALLOW_LOW_MEMORY="${OPENMAAS_ALLOW_LOW_MEMORY:-0}"

CORE_SERVICES=(
  postgres
  redis
  minio
  nacos
  model-service
  dataset-service
  artifact-service
  training-service
  compress-service
  admin-service
  maas-gateway
  maas-web
)

CORE_BUILD_SERVICES=(
  model-service
  dataset-service
  artifact-service
  training-service
  compress-service
  admin-service
  maas-gateway
)

while [[ $# -gt 0 ]]; do
  case "$1" in
    --build-only) BUILD_ONLY=true; shift;;
    --no-build) NO_BUILD=true; shift;;
    --down) DOWN=true; shift;;
    --allow-low-memory) ALLOW_LOW_MEMORY=1; shift;;
    *) echo "[error] unknown arg: $1"; exit 1;;
  esac
done

command -v docker >/dev/null 2>&1 || { echo "[error] 需要 Docker"; exit 1; }
docker compose version >/dev/null 2>&1 || { echo "[error] 需要 Docker Compose v2"; exit 1; }
command -v curl >/dev/null 2>&1 || { echo "[error] 需要 curl"; exit 1; }

if [[ ! -f "$ENV_FILE" ]]; then
  bash "$ROOT/deploy/scripts/quickstart.sh" --dry-run
fi

cd "$COMPOSE_DIR"
COMPOSE=(docker compose --env-file "$ENV_FILE" \
  -f docker-compose.yml -f docker-compose.quickstart.yml)

if $DOWN; then
  echo "[core] 停止核心栈（保留数据）"
  "${COMPOSE[@]}" stop "${CORE_SERVICES[@]}"
  echo "[core] 已停止"
  exit 0
fi

mem_gb="$(awk '/MemTotal/ {printf "%.1f", $2/1024/1024}' /proc/meminfo)"
echo "[core] 当前 WSL 内存：${mem_gb} GB"
if awk "BEGIN {exit !($mem_gb < 9)}"; then
  if [[ "$ALLOW_LOW_MEMORY" != "1" ]]; then
    cat <<EOF
[error] 当前 WSL 内存低于 9 GB，核心栈可能 OOM。
        建议在 .wslconfig 设置 memory=10GB 后执行 wsl --shutdown。
        如确需继续：
          OPENMAAS_ALLOW_LOW_MEMORY=1 bash deploy/scripts/verify-core-stack.sh
EOF
    exit 1
  fi
  echo "[warn] 低内存模式：可能 OOM，请监控 docker stats"
fi

if ! $NO_BUILD; then
  echo "[core] 构建核心 Java 服务"
  OPENMAAS_BUILD_SERVICES="${CORE_BUILD_SERVICES[*]}" \
    bash "$ROOT/deploy/scripts/verify-build-minimal.sh"
fi

if $BUILD_ONLY; then
  echo "[core] 构建完成，未启动"
  exit 0
fi

MINIO_IMAGE="$(grep -E '^MINIO_IMAGE=' "$ENV_FILE" | head -1 | cut -d= -f2- || true)"
MINIO_IMAGE="${MINIO_IMAGE:-pgsty/silo:RELEASE.2026-12-16T00-00-00Z}"
if ! docker image inspect "$MINIO_IMAGE" >/dev/null 2>&1; then
  echo "[core] 拉取对象存储镜像（Silo）：$MINIO_IMAGE"
  if ! docker pull "$MINIO_IMAGE"; then
    cat <<EOF
[error] 对象存储镜像（Silo）不可拉取：$MINIO_IMAGE
        固定 tag 不会绕过 registry 403。请检查：
        - Docker Desktop 代理
        - Docker Hub 镜像源是否支持 pgsty/silo
        - 是否需要在可访问环境 docker save/load
EOF
    exit 1
  fi
fi

echo "[core] 启动核心栈"
"${COMPOSE[@]}" up -d "${CORE_SERVICES[@]}"

echo "[core] 等待网关健康"
gateway_ok=false
for _ in $(seq 1 90); do
  if curl -fsS http://localhost:18080/actuator/health >/dev/null 2>&1; then
    gateway_ok=true
    break
  fi
  sleep 2
done
if ! $gateway_ok; then
  echo "[error] 网关未在 180 秒内健康"
  "${COMPOSE[@]}" ps
  "${COMPOSE[@]}" logs --tail=80 maas-gateway || true
  exit 1
fi

echo "[core] 等待前端"
web_ok=false
for _ in $(seq 1 60); do
  if curl -fsS http://localhost:5173/ >/dev/null 2>&1; then
    web_ok=true
    break
  fi
  sleep 2
done
if ! $web_ok; then
  echo "[warn] 前端未在 120 秒内就绪，继续检查登录"
  "${COMPOSE[@]}" logs --tail=80 maas-web || true
fi

admin_password="$(grep -E '^ADMIN_INITIAL_PASSWORD=' "$ENV_FILE" | head -1 | cut -d= -f2-)"
login_ok=false
for _ in $(seq 1 30); do
  login_code="$(curl -sS -o /tmp/openmaas-login.json -w '%{http_code}' \
    -X POST http://localhost:18080/api/v1/auth/token \
    -H 'Content-Type: application/json' \
    --data "{\"username\":\"admin\",\"password\":\"${admin_password}\"}" || true)"
  if [[ "$login_code" == "200" ]]; then
    login_ok=true
    break
  fi
  sleep 2
done
rm -f /tmp/openmaas-login.json

"${COMPOSE[@]}" ps

if $login_ok; then
  echo "[core] 管理员登录检查通过"
else
  echo "[warn] 管理员登录未通过，请检查 admin-service 日志"
  "${COMPOSE[@]}" logs --tail=80 admin-service || true
fi

cat <<EOF

==========================================
OpenMaas 核心栈已启动
  Web:      http://localhost:5173
  Gateway:  http://localhost:18080
  账号:     admin
  密码:     ${admin_password}
  登录检查: $($login_ok && echo 通过 || echo 未通过)
  停止:     bash deploy/scripts/verify-core-stack.sh --down
==========================================
EOF
