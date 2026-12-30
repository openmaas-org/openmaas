#!/usr/bin/env bash
# =============================================================
# quickstart.sh —— OpenMaas CPU 单机快速体验（源码构建）
# 用法：
#   bash deploy/scripts/quickstart.sh              # 源码构建（自动检测宿主机 IP 并开放局域网访问）
#   OPENMAAS_REGISTRY=ghcr.io/openmaas-org \
#     bash deploy/scripts/quickstart.sh --pull     # 拉取公共预构建镜像
#   bash deploy/scripts/quickstart.sh --mirror https://docker.m.daocloud.io
#   bash deploy/scripts/quickstart.sh --china-mirror
#   bash deploy/scripts/quickstart.sh --host-ip 192.0.2.20   # 指定对外访问 IP
#   MAAS_HOST_IP=127.0.0.1 bash deploy/scripts/quickstart.sh   # 仅本机访问，不开放局域网
#   bash deploy/scripts/quickstart.sh --skip-preflight         # 跳过启动前环境预检（不推荐首次部署）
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
HOST_IP_ARG=""
SKIP_PREFLIGHT=false
WITH_CLAMAV=false
REBUILD_CLAMAV=false

while [[ $# -gt 0 ]]; do
  case "$1" in
    --dry-run) DRY_RUN=true; shift;;
    --pull) PULL_IMAGES=true; shift;;
    --mirror) IMAGE_MIRROR="${2:-}"; [[ -n "$IMAGE_MIRROR" ]] || { echo "[error] --mirror 需要 URL"; exit 1; }; shift 2;;
    --china-mirror) IMAGE_MIRROR="https://docker.m.daocloud.io"; shift;;
    --host-ip) HOST_IP_ARG="${2:-}"; [[ -n "$HOST_IP_ARG" ]] || { echo "[error] --host-ip 需要 IP"; exit 1; }; shift 2;;
    --skip-preflight) SKIP_PREFLIGHT=true; shift;;
    --with-clamav) WITH_CLAMAV=true; shift;;
    --rebuild-clamav) REBUILD_CLAMAV=true; shift;;
    *) echo "[error] unknown arg: $1"; exit 1;;
  esac
done

if $SKIP_PREFLIGHT; then
  echo "[quickstart] 跳过环境预检（--skip-preflight）"
elif [[ -f "$ROOT/deploy/scripts/preflight-env.sh" ]]; then
  if ! bash "$ROOT/deploy/scripts/preflight-env.sh"; then
    echo "[error] 环境预检未通过：请按上方提示修复；参考 docs/ref/deployment-faq/00-prerequisites.md；临时跳过可加 --skip-preflight" >&2
    exit 1
  fi
fi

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

# get_env_value KEY：读取 .env.quickstart 中首个同名配置的值。
get_env_value() {
  local key="$1"
  grep -E "^${key}=" "$ENV_FILE" | head -1 | cut -d= -f2- || true
}

# set_env_value KEY VALUE：覆盖或追加 .env.quickstart 配置项。
set_env_value() {
  local key="$1" value="$2"
  if grep -q "^${key}=" "$ENV_FILE"; then
    sed -i "s#^${key}=.*#${key}=${value}#" "$ENV_FILE"
  else
    printf '%s=%s\n' "$key" "$value" >> "$ENV_FILE"
  fi
}

# set_default_env KEY VALUE：为空或缺失时写入默认值，不覆盖用户非空配置。
set_default_env() {
  local key="$1" value="$2" current
  current="$(get_env_value "$key")"
  if [[ -n "$current" ]]; then
    return 0
  fi
  set_env_value "$key" "$value"
}

# detect_host_ip：探测宿主机默认出口 IPv4；失败时回退 127.0.0.1。
detect_host_ip() {
  local ip=""
  if command -v ip >/dev/null 2>&1; then
    ip="$(ip route get 1.1.1.1 2>/dev/null | awk '{for (i=1;i<=NF;i++) if ($i=="src") {print $(i+1); exit}}')"
  fi
  if [[ -z "$ip" ]] && command -v hostname >/dev/null 2>&1; then
    ip="$(hostname -I 2>/dev/null | awk '{print $1}')"
  fi
  if [[ "$ip" =~ ^[0-9]+\.[0-9]+\.[0-9]+\.[0-9]+$ ]]; then
    printf '%s' "$ip"
  else
    printf '127.0.0.1'
  fi
}

# configure_public_access：按访问 IP 同步 Web/网关/对象存储（Silo）对外地址与 Vite 允许主机。
configure_public_access() {
  local explicit="$1" ip="$2"
  local public_port web_port minio_api_port minio_console_port
  public_port="$(get_env_value MAAS_PUBLIC_PORT)"; public_port="${public_port:-18080}"
  web_port=5173
  minio_api_port=19000
  minio_console_port=19001

  set_env_value MAAS_HOST_IP "$ip"

  if [[ "$ip" == "127.0.0.1" || "$ip" == "localhost" ]]; then
    set_env_value MAAS_PUBLIC_HOST "localhost:${public_port}"
    set_env_value MAAS_WEB_BASE_URL "http://localhost:${web_port}"
    set_env_value MINIO_PUBLIC_ENDPOINT "http://127.0.0.1:${minio_api_port}"
    set_env_value MINIO_SERVER_URL "http://127.0.0.1:${minio_api_port}"
    set_env_value MINIO_BROWSER_REDIRECT_URL "http://127.0.0.1:${minio_console_port}"
    set_env_value VITE_ALLOWED_HOSTS "localhost,127.0.0.1"
    set_env_value MINIO_API_CORS_ALLOW_ORIGIN "http://localhost:${web_port},http://127.0.0.1:${web_port},http://localhost:${public_port},http://127.0.0.1:${public_port}"
    return 0
  fi

  if [[ "$explicit" == "true" ]]; then
    set_env_value MAAS_PUBLIC_HOST "${ip}:${public_port}"
    set_env_value MAAS_WEB_BASE_URL "http://${ip}:${web_port}"
    set_env_value MINIO_PUBLIC_ENDPOINT "http://${ip}:${minio_api_port}"
    set_env_value MINIO_SERVER_URL "http://${ip}:${minio_api_port}"
    set_env_value MINIO_BROWSER_REDIRECT_URL "http://${ip}:${minio_console_port}"
    set_env_value VITE_ALLOWED_HOSTS "localhost,127.0.0.1,${ip}"
    set_env_value MINIO_API_CORS_ALLOW_ORIGIN "http://localhost:${web_port},http://127.0.0.1:${web_port},http://${ip}:${web_port},http://localhost:${public_port},http://127.0.0.1:${public_port},http://${ip}:${public_port}"
    return 0
  fi

  # 自动检测到局域网 IP 时只替换回环默认值，保留用户自定义域名/地址。
  local key value fallback
  for item in \
    "MAAS_PUBLIC_HOST:${ip}:${public_port}" \
    "MAAS_WEB_BASE_URL:http://${ip}:${web_port}" \
    "MINIO_PUBLIC_ENDPOINT:http://${ip}:${minio_api_port}" \
    "MINIO_SERVER_URL:http://${ip}:${minio_api_port}" \
    "MINIO_BROWSER_REDIRECT_URL:http://${ip}:${minio_console_port}"; do
    key="${item%%:*}"
    value="${item#*:}"
    fallback="$(get_env_value "$key")"
    if [[ -z "$fallback" || "$fallback" == *"localhost"* || "$fallback" == *"127.0.0.1"* ]]; then
      set_env_value "$key" "$value"
    fi
  done

  fallback="$(get_env_value VITE_ALLOWED_HOSTS)"
  if [[ -z "$fallback" ]]; then
    fallback="localhost,127.0.0.1"
  fi
  if [[ ",${fallback}," != *",${ip},"* ]]; then
    set_env_value VITE_ALLOWED_HOSTS "${fallback},${ip}"
  fi

  fallback="$(get_env_value MINIO_API_CORS_ALLOW_ORIGIN)"
  for value in "http://${ip}:${web_port}" "http://${ip}:${public_port}"; do
    if [[ ",${fallback}," != *",${value},"* ]]; then
      if [[ -z "$fallback" ]]; then
        fallback="$value"
      else
        fallback="${fallback},${value}"
      fi
    fi
  done
  set_env_value MINIO_API_CORS_ALLOW_ORIGIN "$fallback"
}

# print_access_info PASSWORD：输出本机、局域网与远程端口转发访问方式。
print_access_info() {
  local password="$1" host_ip public_port
  host_ip="$(get_env_value MAAS_HOST_IP)"; host_ip="${host_ip:-127.0.0.1}"
  public_port="$(get_env_value MAAS_PUBLIC_PORT)"; public_port="${public_port:-18080}"

  printf '\nOpenMaas Quickstart 已启动\n'
  printf '  Web（本机 / SSH 隧道）: http://localhost:5173\n'
  if [[ "$host_ip" != "127.0.0.1" && "$host_ip" != "localhost" ]]; then
    printf '  Web（局域网 / 云主机）: http://%s:5173\n' "$host_ip"
    printf '  Gateway（API / 健康检查）: http://%s:%s  （不是 Web 登录页）\n' "$host_ip" "$public_port"
    printf '  Silo 控制台（对象存储）: http://%s:19001\n' "$host_ip"
  else
    printf '  Gateway（API / 健康检查）: http://localhost:%s  （不是 Web 登录页）\n' "$public_port"
    printf '  Silo 控制台（对象存储）: http://127.0.0.1:19001\n'
  fi
  printf '  账号: admin\n  密码: %s\n' "$password"
  printf '  远程 SSH / IDE 建议端口转发（5173 Web、19000 文件预览、18080/19001 可选）：\n'
  printf '    ssh -N -L 5173:127.0.0.1:5173 -L 19000:127.0.0.1:19000 -L 18080:127.0.0.1:18080 -L 19001:127.0.0.1:19001 <user>@<host>\n'
  if [[ "$host_ip" != "127.0.0.1" && "$host_ip" != "localhost" ]]; then
    printf '  提示：局域网/云主机访问需在防火墙或安全组放行 5173 与 19000；公网暴露请使用 TLS/反向代理。\n'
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
    "__PLATFORM_INSTANCE_ID__:$(gen_secret | cut -c1-12)"
  )
  for item in "${replacements[@]}"; do
    key="${item%%:*}"
    value="${item#*:}"
    sed -i "s#${key}#${value}#g" "$ENV_FILE"
  done
else
  echo "[quickstart] 复用 $ENV_FILE"
fi

if ! grep -q '^MAAS_PLATFORM_INSTANCE_ID=' "$ENV_FILE"; then
  printf 'MAAS_PLATFORM_INSTANCE_ID=%s\n' "$(gen_secret | cut -c1-12)" >> "$ENV_FILE"
fi
INSTANCE_ID="$(grep -E '^MAAS_PLATFORM_INSTANCE_ID=' "$ENV_FILE" | head -1 | cut -d= -f2- || true)"
if [[ -z "$INSTANCE_ID" ]]; then
  INSTANCE_ID="$(gen_secret | cut -c1-12)"
  sed -i "s#^MAAS_PLATFORM_INSTANCE_ID=.*#MAAS_PLATFORM_INSTANCE_ID=${INSTANCE_ID}#" "$ENV_FILE"
fi
if ! grep -q '^GATEWAY_AUTH_REFRESH_COOKIE=' "$ENV_FILE"; then
  printf 'GATEWAY_AUTH_REFRESH_COOKIE=maas_refresh_%s\n' "$INSTANCE_ID" >> "$ENV_FILE"
fi

set_default_env MANAGEMENT_HOST host.docker.internal
set_default_env MANAGEMENT_WS_PORT 18080
set_default_env MANAGEMENT_S3_PORT 19000
set_default_env MAAS_ADMIN_URL http://host.docker.internal:18090
set_default_env MAAS_PUBLIC_PORT 18080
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

ENV_HOST_IP="$(get_env_value MAAS_HOST_IP)"
HOST_IP_EXPLICIT=false
if [[ -n "$HOST_IP_ARG" ]]; then
  HOST_IP="$HOST_IP_ARG"; HOST_IP_EXPLICIT=true
elif [[ -n "${MAAS_HOST_IP:-}" ]]; then
  HOST_IP="$MAAS_HOST_IP"; HOST_IP_EXPLICIT=true
elif [[ -n "$ENV_HOST_IP" && "$ENV_HOST_IP" != "127.0.0.1" && "$ENV_HOST_IP" != "localhost" ]]; then
  HOST_IP="$ENV_HOST_IP"
else
  HOST_IP="$(detect_host_ip)"
fi
configure_public_access "$HOST_IP_EXPLICIT" "$HOST_IP"
echo "[quickstart] 访问地址已配置: MAAS_HOST_IP=${HOST_IP}（仅本机可用 MAAS_HOST_IP=127.0.0.1 或 --host-ip 127.0.0.1）"

if grep -q '__[A-Z_]*__' "$ENV_FILE"; then
  echo "[error] $ENV_FILE 仍有未替换的占位符，请删除后重试"
  exit 1
fi

VERSION="$(grep -E '^MAAS_RELEASE_TAG=' "$ENV_FILE" | head -1 | cut -d= -f2- || true)"
VERSION="${VERSION:-0.2.1}"

if $WITH_CLAMAV && ! $DRY_RUN; then
  CLAMAV_IMAGE="$(get_env_value MAAS_CLAMAV_IMAGE)"
  CLAMAV_IMAGE="${CLAMAV_IMAGE:-maas/security-clamd:${VERSION}}"
  if $REBUILD_CLAMAV || ! docker image inspect "$CLAMAV_IMAGE" >/dev/null 2>&1; then
    echo "[quickstart] 构建可选 ClamAV 镜像：$CLAMAV_IMAGE"
    bash "$ROOT/deploy/scripts/build-clamav.sh" --image "$CLAMAV_IMAGE" || {
      echo "[error] ClamAV 镜像构建失败；未启用 ClamAV" >&2
      exit 1
    }
  fi
fi

cd "$COMPOSE_DIR"
COMPOSE_EXTRA=()
if $WITH_CLAMAV; then
  COMPOSE_EXTRA=(-f docker-compose.clamav.yml --profile clamav)
fi
echo "[quickstart] 校验 Compose 配置"
docker compose --env-file "$ENV_FILE" \
  -f docker-compose.yml -f docker-compose.quickstart.yml "${COMPOSE_EXTRA[@]}" config >/dev/null

if $DRY_RUN; then
  echo "[quickstart] dry-run 完成：配置有效，未构建/启动"
  exit 0
fi

MINIO_IMAGE="$(grep -E '^MINIO_IMAGE=' "$ENV_FILE" | head -1 | cut -d= -f2- || true)"
MINIO_IMAGE="${MINIO_IMAGE:-pgsty/silo:RELEASE.2026-12-16T00-00-00Z}"
if ! docker image inspect "$MINIO_IMAGE" >/dev/null 2>&1; then
  echo "[quickstart] 拉取对象存储镜像（Silo）：$MINIO_IMAGE"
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

if $PULL_IMAGES; then
  : "${OPENMAAS_REGISTRY:?--pull 需要设置 OPENMAAS_REGISTRY，例如 ghcr.io/openmaas-org}"
  mapfile -t local_images < <(
    docker compose --env-file "$ENV_FILE" \
      -f docker-compose.yml -f docker-compose.quickstart.yml "${COMPOSE_EXTRA[@]}" config --images \
      | grep '^maas/' | grep -v '^maas/security-clamd:' | sort -u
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
    -f docker-compose.yml -f docker-compose.quickstart.yml "${COMPOSE_EXTRA[@]}" up -d --no-build
  ADMIN_PASSWORD="$(get_env_value ADMIN_INITIAL_PASSWORD)"
  print_access_info "$ADMIN_PASSWORD"
  exit 0
fi

echo "[quickstart] 构建 Maven 依赖基础镜像"
bash "$ROOT/deploy/scripts/build-maven-deps.sh" --tag "$VERSION"

echo "[quickstart] 构建 CPU 运行时基础镜像"
bash "$ROOT/deploy/scripts/build-base.sh" --vendor cpu --tag "$VERSION"

echo "[quickstart] 启动单机栈（首次构建耗时较长）"
docker compose --env-file "$ENV_FILE" \
  -f docker-compose.yml -f docker-compose.quickstart.yml "${COMPOSE_EXTRA[@]}" up -d --build

ADMIN_PASSWORD="$(get_env_value ADMIN_INITIAL_PASSWORD)"
if $WITH_CLAMAV; then echo "[quickstart] ClamAV 已启用（security-clamd）"; fi
print_access_info "$ADMIN_PASSWORD"
