#!/usr/bin/env bash
# 全量构建并发布「预置运行时组件」：多架构（amd64,arm64）+ 小版本自增。
# 用法：bash deploy/scripts/build-runtimes.sh [--tag X.Y.Z] [--platform linux/amd64,linux/arm64] [--no-bump]
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
REGISTRY="${MAAS_REGISTRY_PUBLIC_URL:-registry.example.com:15000}"
PLATFORM="linux/amd64,linux/arm64"
TAG=""; BUMP=true
while [[ $# -gt 0 ]]; do
  case "$1" in
    --tag) TAG="$2"; shift 2;;
    --platform) PLATFORM="$2"; shift 2;;
    --no-bump) BUMP=false; shift;;
    *) echo "unknown arg: $1"; exit 1;;
  esac
done
if [[ -z "$TAG" ]]; then
  if $BUMP; then TAG="$(bash "$ROOT/deploy/scripts/bump-release-tag.sh")"; else TAG="$(bash "$ROOT/deploy/scripts/bump-release-tag.sh" --print)"; fi
fi
# 多架构基础镜像：使用官方 python:3.12-slim（多架构），避免依赖平台 flavor 的单架构限制
export BASE_IMAGE="${RUNTIME_BASE_IMAGE:-python:3.12-slim}"
ROLES=(model-ollama-worker model-trainer model-compressor dataset-importer model-puller model-scanner model-inference-worker imagegen-worker)
echo "[build-runtimes] tag=$TAG platform=$PLATFORM registry=$REGISTRY base=$BASE_IMAGE"
for r in "${ROLES[@]}"; do
  echo "=== build $r ==="
  bash "$ROOT/deploy/scripts/build-components.sh" --role "$r" --tag "$TAG" \
    --platform "$PLATFORM" --registry "$REGISTRY" --push
done
# image-scanner：基础 + 安全叠加（trivy/syft）
echo "=== build image-scanner (base) ==="
bash "$ROOT/deploy/scripts/build-components.sh" --role image-scanner --tag "$TAG" \
  --platform "$PLATFORM" --registry "$REGISTRY" --push
echo "=== build image-scanner (security) ==="
# 安全叠加必须基于已构建的 image-scanner 镜像（而非 RUNTIME_BASE_IMAGE）
BASE_IMAGE="${REGISTRY}/maas/image-scanner:${TAG}" \
  bash "$ROOT/deploy/scripts/build-components.sh" --role image-scanner --tag "$TAG" --security \
  --platform "$PLATFORM" --registry "$REGISTRY" --push
echo "[build-runtimes] done tag=$TAG"
