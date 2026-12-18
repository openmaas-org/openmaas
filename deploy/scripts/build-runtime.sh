#!/usr/bin/env bash
# 局部构建单个运行时组件（多架构，默认不升级版本）。小型优化的快速通道。
# 备忘见 docs/ref/multi-arch-build.md「局部构建（快通道）」。
#
# 用法：
#   bash deploy/scripts/build-runtime.sh model-puller
#   bash deploy/scripts/build-runtime.sh scanner --security
#   bash deploy/scripts/build-runtime.sh model-ollama-worker --tag 0.2.2
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
ROLE="${1:?用法: build-runtime.sh <role> [--security] [--tag X] [--platform ...] [--registry host:port]}"
shift
SECURITY=false
TAG=""
PLATFORM="${MAAS_PLATFORMS:-linux/amd64,linux/arm64}"
REGISTRY="${MAAS_REGISTRY_PUBLIC_URL:-registry.example.com:15000}"
while [[ $# -gt 0 ]]; do
  case "$1" in
    --security) SECURITY=true; shift;;
    --tag) TAG="$2"; shift 2;;
    --platform) PLATFORM="$2"; shift 2;;
    --registry) REGISTRY="$2"; shift 2;;
    *) echo "unknown arg: $1"; exit 1;;
  esac
done
if [[ -z "$TAG" ]]; then
  TAG="$(grep -E '^MAAS_RELEASE_TAG=' "$ROOT/deploy/docker-compose/.env" | head -1 | cut -d= -f2- || true)"
  TAG="${TAG:-0.2.1}"
fi
EXTRA=()
if $SECURITY; then
  EXTRA+=(--security)
  export BASE_IMAGE="${REGISTRY}/maas/${ROLE}:${TAG}"
else
  export BASE_IMAGE="${RUNTIME_BASE_IMAGE:-python:3.12-slim}"
fi
echo "[build-runtime] role=$ROLE tag=$TAG security=$SECURITY platform=$PLATFORM base=$BASE_IMAGE"
bash "$ROOT/deploy/scripts/build-components.sh" --role "$ROLE" --tag "$TAG" "${EXTRA[@]}" \
  --platform "$PLATFORM" --registry "$REGISTRY" --push
cat <<TIP
[build-runtime] 完成。重建管理面实例（仅受影响服务）：
  cd deploy/docker-compose && docker compose up -d --force-recreate ${ROLE}
TIP
