#!/usr/bin/env bash
# =============================================================
# build-base.sh —— 构建运行时基础镜像 maas/flavor/<vendor>（两阶段之第一阶段）
# 用法：
#   bash build-base.sh [--vendor nvidia|amd|cpu] [--base <image>] [--tag <tag>]
#        [--platform linux/amd64,linux/arm64] [--registry <addr>] [--push]
# 说明：
#   - 基础镜像含 apt 系统依赖 + Python 公共依赖（少变）；应用镜像基于它，只做 COPY+pip（快）。
#   - 单机开发：默认本地构建（单架构）；多节点/多架构：提供 --registry + --platform + --push。
# =============================================================
set -euo pipefail
cd "$(dirname "$0")/../.."

VENDOR=""; BASE_IMAGE=""; TAG="0.1.0"; PLATFORM=""; REGISTRY=""; PUSH=false
while [[ $# -gt 0 ]]; do
  case "$1" in
    --vendor) VENDOR="$2"; shift 2;;
    --base) BASE_IMAGE="$2"; shift 2;;
    --tag) TAG="$2"; shift 2;;
    --platform) PLATFORM="$2"; shift 2;;
    --registry) REGISTRY="$2"; shift 2;;
    --push) PUSH=true; shift;;
    *) echo "unknown arg: $1"; exit 1;;
  esac
done

if [[ -z "$VENDOR" ]]; then
  VENDOR=$(bash deploy/scripts/detect-env.sh --json | sed -n 's/.*"vendor":"\([a-z]*\)".*/\1/p')
fi
case "$VENDOR" in
  nvidia) BASE_IMAGE="${BASE_IMAGE:-nvidia/cuda:12.4.1-cudnn-runtime-ubuntu22.04}";;
  amd)    BASE_IMAGE="${BASE_IMAGE:-rocm/dev-ubuntu-22.04:latest}";;
  *)      BASE_IMAGE="${BASE_IMAGE:-python:3.12-slim}"; VENDOR="cpu";;
esac

NAME="maas/flavor/${VENDOR}:${TAG}"
ALIAS="maas/flavor/${VENDOR}:latest"
[[ -n "$REGISTRY" ]] && { NAME="${REGISTRY}/maas/flavor/${VENDOR}:${TAG}"; ALIAS="${REGISTRY}/maas/flavor/${VENDOR}:latest"; }

APT_MIRROR="${MAAS_APT_MIRROR:-mirrors.aliyun.com}"
PIP_INDEX_URL="${MAAS_PIP_INDEX_URL:-https://mirrors.aliyun.com/pypi/simple/}"

echo "[build-base] vendor=$VENDOR base=$BASE_IMAGE tag=$TAG platform=${PLATFORM:-local}"

if [[ -n "$PLATFORM" ]]; then
  docker buildx build --platform "$PLATFORM" \
    -f deploy/scripts/Dockerfile.base \
    --build-arg BASE_IMAGE="$BASE_IMAGE" \
    --build-arg APT_MIRROR="$APT_MIRROR" \
    --build-arg PIP_INDEX_URL="$PIP_INDEX_URL" \
    -t "$NAME" -t "$ALIAS" --push .
else
  docker build -f deploy/scripts/Dockerfile.base \
    --build-arg BASE_IMAGE="$BASE_IMAGE" \
    --build-arg APT_MIRROR="$APT_MIRROR" \
    --build-arg PIP_INDEX_URL="$PIP_INDEX_URL" \
    -t "$NAME" -t "$ALIAS" .
  if $PUSH && [[ -n "$REGISTRY" ]]; then
    docker push "$NAME"; docker push "$ALIAS"
  fi
fi

echo "[build-base] done: $NAME"
