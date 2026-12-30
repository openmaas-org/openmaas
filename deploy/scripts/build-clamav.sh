#!/usr/bin/env bash
# =============================================================
# build-clamav.sh —— 手动构建 ClamAV（security-clamd）镜像
# 用法：
#   bash deploy/scripts/build-clamav.sh
#   bash deploy/scripts/build-clamav.sh --tag 0.2.1
#   bash deploy/scripts/build-clamav.sh --platform linux/amd64
#   bash deploy/scripts/build-clamav.sh --platform linux/arm64
#   bash deploy/scripts/build-clamav.sh --platform linux/amd64,linux/arm64 \
#     --registry ghcr.io/openmaas-org --push --tag 0.2.1
# 说明：
#   - 仅构建镜像，不启动服务、不修改正在运行的栈
#   - 默认构建当前宿主机架构；多架构/指定架构需要 docker buildx
#   - 构建期 freshclam 需要网络；离线可用 --skip-freshclam
# =============================================================
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
TAG="${MAAS_RELEASE_TAG:-0.2.1}"
PLATFORM=""
REGISTRY=""
IMAGE=""
PUSH=false
SKIP_FRESHCALM=false
NO_CACHE=false

while [[ $# -gt 0 ]]; do
  case "$1" in
    --tag) TAG="$2"; shift 2;;
    --platform) PLATFORM="$2"; shift 2;;
    --registry) REGISTRY="${2%/}"; shift 2;;
    --image) IMAGE="$2"; shift 2;;
    --push) PUSH=true; shift;;
    --skip-freshclam) SKIP_FRESHCALM=true; shift;;
    --no-cache) NO_CACHE=true; shift;;
    -h|--help)
      sed -n '2,18p' "$0"; exit 0;;
    *) echo "[error] unknown arg: $1" >&2; exit 2;;
  esac
done

command -v docker >/dev/null 2>&1 || { echo "[error] 需要 Docker" >&2; exit 1; }

arch="$(uname -m)"
case "$arch" in
  x86_64|amd64) HOST_PLATFORM="linux/amd64";;
  aarch64|arm64) HOST_PLATFORM="linux/arm64";;
  *) HOST_PLATFORM="linux/${arch}";;
esac

[[ -n "$PLATFORM" ]] || PLATFORM="$HOST_PLATFORM"
if [[ -z "$IMAGE" ]]; then
  if [[ -n "$REGISTRY" ]]; then
    IMAGE="${REGISTRY}/maas/security-clamd:${TAG}"
  else
    IMAGE="maas/security-clamd:${TAG}"
  fi
fi

build_args=()
$SKIP_FRESHCALM && build_args+=(--build-arg CLAMAV_SKIP_FRESHCALM=1)
$NO_CACHE && build_args+=(--no-cache)

echo "[build-clamav] image=${IMAGE} platform=${PLATFORM} skip_freshclam=${SKIP_FRESHCALM}"
if [[ "$PLATFORM" == *","* || "$PLATFORM" != "$HOST_PLATFORM" || -n "$REGISTRY" || "$PUSH" == true ]]; then
  command -v docker >/dev/null 2>&1 || { echo "[error] 需要 Docker buildx" >&2; exit 1; }
  buildx_args=(buildx build --platform "$PLATFORM" -f "$ROOT/deploy/clamav/Dockerfile" "${build_args[@]}" -t "$IMAGE")
  if [[ -n "$REGISTRY" || "$PUSH" == true ]]; then
    if [[ "$PLATFORM" == *","* && -z "$REGISTRY" ]]; then
      echo "[error] 多架构构建需要 --registry 并推送" >&2; exit 2
    fi
    docker "${buildx_args[@]}" --push "$ROOT"
  else
    if [[ "$PLATFORM" == *","* ]]; then
      echo "[error] 多架构构建需要 --registry 并推送" >&2; exit 2
    fi
    docker "${buildx_args[@]}" --load "$ROOT"
  fi
else
  docker build -f "$ROOT/deploy/clamav/Dockerfile" "${build_args[@]}" -t "$IMAGE" "$ROOT"
fi

echo "[build-clamav] done: $IMAGE"
