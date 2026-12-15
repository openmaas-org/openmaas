#!/usr/bin/env bash
# =============================================================
# quickstart.sh —— OpenMaas CPU 单机快速体验（源码构建）
# 用法：
#   bash deploy/scripts/quickstart.sh              # 源码构建
#   OPENMAAS_REGISTRY=ghcr.io/solomonxu \
#     bash deploy/scripts/quickstart.sh --pull     # 拉取公共预构建镜像
#   bash deploy/scripts/quickstart.sh --mirror https://docker.m.daocloud.io
#   bash deploy/scripts/quickstart.sh --china-mirror
# 说明：
#   - 首次运行生成 deploy/docker-compose/.env.quickstart 和随机密钥
#   - 源码构建仅使用公共上游镜像与本地构建，不依赖内部 registry
#   - 默认不启动 image-scanner 与可选 App Plane
#   - 停库：cd deploy/docker-compose && docker compose --env-file .env.quickstart down
# =============================================================
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
COMPOSE_DIR="$ROOT/deploy/docker-compose"
ENV_FILE="$COMPOSE_DIR/.env.quickstart"
ENV_TEMPLATE="$COMPOSE_DIR/quickstart.env.example"
DRY_RUN=false
PULL_IMAGES=false
IMAGE_MIRROR=""

while [[ $# -gt 0 ]]; do
  case "$1" in
    --dry-run) DRY_RUN=true; shift;;
    --pull) PULL_IMAGES=true; shift;;
    --mirror) IMAGE_MIRROR="${2:-}"; [[ -n "$IMAGE_MIRROR" ]] || { echo "[error] --mirror 需要 URL"; exit 1; }; shift 2;;
    --china-mirror) IMAGE_MIRROR="https://docker.m.daocloud.io"; shift;;
    *) echo "[error] unknown arg: $1"; exit 1;;
  esac
done

command -v docker >/dev/null 2>&1 || { echo "[error] 需要 Docker"; exit 1; }
docker compose version >/dev/null 2>&1 || { echo "[error] 需要 Docker Compose v2"; exit 1; }

gen_secret() {
  if command -v openssl >/dev/null 2>&1; then
    openssl rand -hex 16
  else
    od -An -tx1 -N16 /dev/urandom | tr -d ' \n'
  fi
}

gen_password() {
  local value
  value="$(gen_secret)"
  printf '%s' "${value:0:16}"
}

# set_default_env KEY VALUE：为空或缺失时写入默认值，不覆盖用户非空配置。
set_default_env() {
  local key="$1" value="$2" current
  current="$(grep -E "^${key}=" "$ENV_FILE" | head -1 | cut -d= -f2- || true)"
  if [[ -n "$current" ]]; then
    return 0
  fi
  if grep -q "^${key}=" "$ENV_FILE"; then
    sed -i "s#^${key}=.*#${key}=${value}#" "$ENV_FILE"
  else
    printf '%s=%s\n' "$key" "$value" >> "$ENV_FILE"
  fi
}

if [[ ! -f "$ENV_FILE" ]]; then
  echo "[quickstart] 生成 $ENV_FILE"
  cp "$ENV_TEMPLATE" "$ENV_FILE"
  chmod 600 "$ENV_FILE"

  replacements=(
    "__ADMIN_PASSWORD__:$(gen_password)"
    "__DB_PASSWORD__:$(gen_secret)"
    "__MINIO_SECRET_KEY__:$(gen_secret)"
    "__MAAS_SECRET_KEY__:$(gen_secret)"
    "__BOOTSTRAP_TOKEN__:$(gen_secret)"
    "__INTERNAL_TOKEN__:$(gen_secret)"
    "__JWT_SECRET__:$(gen_secret)"
    "__REGISTRY_SECRET__:$(gen_secret)"
  )
  for item in "${replacements[@]}"; do
    key="${item%%:*}"
    value="${item#*:}"
    sed -i "s#${key}#${value}#g" "$ENV_FILE"
  done
else
  echo "[quickstart] 复用 $ENV_FILE"
fi

set_default_env MANAGEMENT_HOST host.docker.internal
set_default_env MANAGEMENT_WS_PORT 18080
set_default_env MANAGEMENT_S3_PORT 19000
set_default_env MAAS_ADMIN_URL http://host.docker.internal:18090
set_default_env MAAS_IMAGE_PULL_PLATFORMS linux/amd64
set_default_env MAAS_IMAGEGEN_GPU_LEASE_ENABLED false
set_default_env MAAS_OLLAMA_WORKER_GPU_LEASE_ENABLED false
set_default_env MAAS_TRAINER_GPU_LEASE_ENABLED false
set_default_env MAAS_INFER_GPU_LEASE_ENABLED false
set_default_env MAAS_COMPRESSOR_GPU_LEASE_ENABLED false
set_default_env INSTALL_MODELSCOPE true
set_default_env TZ Asia/Shanghai
if [[ -n "$IMAGE_MIRROR" ]]; then
  if grep -q '^MAAS_IMAGE_SOURCES_DOCKER_IO=' "$ENV_FILE"; then
    sed -i "s#^MAAS_IMAGE_SOURCES_DOCKER_IO=.*#MAAS_IMAGE_SOURCES_DOCKER_IO=${IMAGE_MIRROR}#" "$ENV_FILE"
  else
    printf 'MAAS_IMAGE_SOURCES_DOCKER_IO=%s\n' "$IMAGE_MIRROR" >> "$ENV_FILE"
  fi
fi

if grep -q '__[A-Z_]*__' "$ENV_FILE"; then
  echo "[error] $ENV_FILE 仍有未替换的占位符，请删除后重试"
  exit 1
fi

VERSION="$(grep -E '^MAAS_RELEASE_TAG=' "$ENV_FILE" | head -1 | cut -d= -f2- || true)"
VERSION="${VERSION:-0.2.0}"

cd "$COMPOSE_DIR"
echo "[quickstart] 校验 Compose 配置"
docker compose --env-file "$ENV_FILE" \
  -f docker-compose.yml -f docker-compose.quickstart.yml config >/dev/null

if $DRY_RUN; then
  echo "[quickstart] dry-run 完成：配置有效，未构建/启动"
  exit 0
fi

MINIO_IMAGE="$(grep -E '^MINIO_IMAGE=' "$ENV_FILE" | head -1 | cut -d= -f2- || true)"
MINIO_IMAGE="${MINIO_IMAGE:-minio/minio:RELEASE.2025-09-07T16-13-09Z}"
if ! docker image inspect "$MINIO_IMAGE" >/dev/null 2>&1; then
  echo "[quickstart] 拉取 MinIO：$MINIO_IMAGE"
  if ! docker pull "$MINIO_IMAGE"; then
    cat <<EOF
[error] MinIO 镜像不可拉取：$MINIO_IMAGE
        固定 tag 不会绕过 registry 403。请检查：
        - Docker Desktop 代理
        - Docker Hub 镜像源是否支持 minio/minio
        - 是否需要在可访问环境 docker save/load
EOF
    exit 1
  fi
fi

if $PULL_IMAGES; then
  : "${OPENMAAS_REGISTRY:?--pull 需要设置 OPENMAAS_REGISTRY，例如 ghcr.io/solomonxu}"
  mapfile -t local_images < <(
    docker compose --env-file "$ENV_FILE" \
      -f docker-compose.yml -f docker-compose.quickstart.yml config --images \
      | grep '^maas/' | sort -u
  )
  local_images+=("maas/flavor/cpu:latest" "maas/maven-deps:latest")
  echo "[quickstart] 拉取公共镜像：$OPENMAAS_REGISTRY"
  for local_image in "${local_images[@]}"; do
    public_image="$OPENMAAS_REGISTRY/maas/${local_image#maas/}"
    echo "  pull $public_image"
    docker pull "$public_image"
    docker tag "$public_image" "$local_image"
  done
  echo "[quickstart] 启动单机栈（使用公共镜像）"
  docker compose --env-file "$ENV_FILE" \
    -f docker-compose.yml -f docker-compose.quickstart.yml up -d --no-build
  ADMIN_PASSWORD="$(grep -E '^ADMIN_INITIAL_PASSWORD=' "$ENV_FILE" | head -1 | cut -d= -f2-)"
  printf '\nOpenMaas Quickstart 已启动\n  Web: http://localhost:5173\n  Gateway: http://localhost:18080\n  账号: admin\n  密码: %s\n' "$ADMIN_PASSWORD"
  exit 0
fi

echo "[quickstart] 构建 Maven 依赖基础镜像"
bash "$ROOT/deploy/scripts/build-maven-deps.sh" --tag "$VERSION"

echo "[quickstart] 构建 CPU 运行时基础镜像"
bash "$ROOT/deploy/scripts/build-base.sh" --vendor cpu --tag "$VERSION"

echo "[quickstart] 启动单机栈（首次构建耗时较长）"
docker compose --env-file "$ENV_FILE" \
  -f docker-compose.yml -f docker-compose.quickstart.yml up -d --build

ADMIN_PASSWORD="$(grep -E '^ADMIN_INITIAL_PASSWORD=' "$ENV_FILE" | head -1 | cut -d= -f2-)"
cat <<EOF

==========================================
OpenMaas Quickstart 已启动
  Web:      http://localhost:5173
  Gateway: http://localhost:18080
  MinIO:    http://127.0.0.1:19001
  账号:     admin
  密码:     ${ADMIN_PASSWORD}
==========================================
EOF
