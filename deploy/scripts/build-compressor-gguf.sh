#!/usr/bin/env bash
# 构建/发布 GGUF 压缩运行时镜像（llama.cpp 转换+量化）。
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
REGISTRY="${MAAS_REGISTRY_HOST:-registry.example.com:15000}"
SCHEME="${MAAS_REGISTRY_SCHEME:-http}"
TAG="gguf-rocm"
BASE_IMAGE="${COMPRESSOR_GGUF_BASE_IMAGE:-public/engine/llama.cpp:full-rocm@sha256:6e4be15490d005f54c63007d1807f7369cfed9aa92870f8726ef032ac64efb2f}"
IMAGE="${REGISTRY}/maas/model-compressor:${TAG}"
cd "$ROOT"
docker build -f runtimes/model-compressor/Dockerfile.gguf \
  --build-arg BASE_IMAGE="$BASE_IMAGE" -t "$IMAGE" .
docker push "$IMAGE" >/dev/null
DIGEST="$(curl -sI -H 'Accept: application/vnd.docker.distribution.manifest.v2+json, application/vnd.oci.image.manifest.v1+json, application/vnd.oci.image.index.v1+json, application/vnd.docker.distribution.manifest.list.v2+json' \
  "${SCHEME}://${REGISTRY}/v2/maas/model-compressor/manifests/${TAG}" \
  | awk 'BEGIN{IGNORECASE=1} /^docker-content-digest:/{print $2}' | tr -d '\r')"
echo "[done] image=$IMAGE"
echo "[done] digest=$DIGEST"
echo "COMPRESSOR_GGUF_IMAGE=${IMAGE}@${DIGEST}"
