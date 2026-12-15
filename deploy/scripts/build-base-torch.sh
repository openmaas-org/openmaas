#!/usr/bin/env bash
# 构建受治理底座：public/base/runtime/python-torch:<python>-<torch>-cpu（多架构）。
# 用法：REGISTRY=registry.example.com:15000 TAG=3.12-2.4.0-cpu bash deploy/scripts/build-base-torch.sh
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
REGISTRY="${REGISTRY:-registry.example.com:15000}"
TAG="${TAG:-3.12-2.4.0-cpu}"
PLATFORMS="${MAAS_PLATFORMS:-linux/amd64,linux/arm64}"
REPO="public/base/runtime/python-torch"
IMAGE="${REGISTRY}/${REPO}:${TAG}"

echo "[build-base-torch] image=${IMAGE} platforms=${PLATFORMS}"
docker buildx build --platform "${PLATFORMS}" \
  -f "${ROOT}/deploy/images/bases/python-torch/Dockerfile" \
  -t "${IMAGE}" --push "${ROOT}"
echo "[build-base-torch] done: ${IMAGE}"
docker buildx imagetools inspect "${IMAGE}" 2>/dev/null | sed -n '1,20p' || true
