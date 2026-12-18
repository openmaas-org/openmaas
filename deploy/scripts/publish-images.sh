#!/usr/bin/env bash
# =============================================================
# publish-images.sh —— 将 Quickstart 本地镜像发布到公共 registry
# 用法：
#   OPENMAAS_REGISTRY=ghcr.io/openmaas-org bash deploy/scripts/publish-images.sh
#   OPENMAAS_REGISTRY=ghcr.io/openmaas-org bash deploy/scripts/publish-images.sh --dry-run
# 前置：
#   - 已执行 deploy/scripts/quickstart.sh 完成本地镜像构建
#   - 已 docker login <registry>
# 说明：
#   - 仅处理 Quickstart 默认服务与基础镜像
#   - 不修改 compose 文件；镜像路径统一为 <registry>/maas/<name>
# =============================================================
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
COMPOSE_DIR="$ROOT/deploy/docker-compose"
ENV_FILE="$COMPOSE_DIR/.env.quickstart"
REGISTRY="${OPENMAAS_REGISTRY:-}"
DRY_RUN=false

while [[ $# -gt 0 ]]; do
  case "$1" in
    --dry-run) DRY_RUN=true; shift;;
    *) echo "[error] unknown arg: $1"; exit 1;;
  esac
done

[[ -n "$REGISTRY" ]] || { echo "[error] 需要 OPENMAAS_REGISTRY，例如 ghcr.io/openmaas-org"; exit 1; }
[[ -f "$ENV_FILE" ]] || { echo "[error] 缺少 $ENV_FILE；请先执行 deploy/scripts/quickstart.sh --dry-run"; exit 1; }

VERSION="$(grep -E '^MAAS_RELEASE_TAG=' "$ENV_FILE" | head -1 | cut -d= -f2- || true)"
VERSION="${VERSION:-0.2.1}"

cd "$COMPOSE_DIR"
mapfile -t local_images < <(
  docker compose --env-file "$ENV_FILE" \
    -f docker-compose.yml -f docker-compose.quickstart.yml config --images \
    | grep '^maas/' | sort -u
)
local_images+=(
  "maas/flavor/cpu:${VERSION}" "maas/flavor/cpu:latest"
  "maas/maven-deps:${VERSION}" "maas/maven-deps:latest"
)

for local_image in "${local_images[@]}"; do
  docker image inspect "$local_image" >/dev/null 2>&1 \
    || { echo "[error] 本地缺少 $local_image；请先完成 Quickstart 构建"; exit 1; }
  public_image="$REGISTRY/maas/${local_image#maas/}"
  echo "[publish] $local_image -> $public_image"
  if $DRY_RUN; then
    continue
  fi
  docker tag "$local_image" "$public_image"
  docker push "$public_image"
done

if $DRY_RUN; then
  echo "[publish] dry-run 完成，未推送"
else
  echo "[publish] 完成。消费者可使用："
  echo "  OPENMAAS_REGISTRY=$REGISTRY bash deploy/scripts/quickstart.sh --pull"
fi
