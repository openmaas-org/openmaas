#!/usr/bin/env bash
# =============================================================
# build-inference-vllm.sh —— 构建/发布 vLLM ROCm 推理封装镜像
# 用法：
#   bash deploy/scripts/build-inference-vllm.sh [--tag vllm-rocm] [--registry HOST:PORT]
#        [--base-image IMAGE] [--no-build] [--no-push]
# 说明：
#   - 与 build-components.sh 的 CPU flavor 路径分离，底座固定为 vLLM ROCm release；
#   - 默认构建 runtimes/inference-worker/Dockerfile 并推送到内置 registry；
#   - --no-build 用本地 maas/model-inference-worker:<tag> 重新打标并推送；
#   - 成功后输出可直接用于 INFER_GPU_IMAGE 的 digest 引用。
# =============================================================
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
REGISTRY="${MAAS_REGISTRY_HOST:-registry.example.com:15000}"
SCHEME="${MAAS_REGISTRY_SCHEME:-http}"
TAG="vllm-rocm"
BASE_IMAGE="${INFER_GPU_BASE_IMAGE:-public.ecr.aws/q9t5s3a7/vllm-release-repo:11c6f3c16ed78ff5-rocm-base}"
BUILD=true
PUSH=true

while [[ $# -gt 0 ]]; do
  case "$1" in
    --tag) TAG="$2"; shift 2;;
    --registry) REGISTRY="$2"; shift 2;;
    --base-image) BASE_IMAGE="$2"; shift 2;;
    --no-build) BUILD=false; shift;;
    --no-push) PUSH=false; shift;;
    -h|--help) sed -n '2,12p' "$0"; exit 0;;
    *) echo "unknown arg: $1"; exit 1;;
  esac
done

IMAGE="${REGISTRY}/maas/model-inference-worker:${TAG}"
cd "$ROOT"

if $BUILD; then
  echo "[build] image=$IMAGE base=$BASE_IMAGE"
  docker build -f runtimes/inference-worker/Dockerfile \
    --build-arg BASE_IMAGE="$BASE_IMAGE" \
    --build-arg INSTALL_INFER_DEPS="" \
    --build-arg TORCH_INDEX_URL="" \
    -t "$IMAGE" .
else
  LOCAL_IMAGE="maas/model-inference-worker:${TAG}"
  echo "[tag] $LOCAL_IMAGE -> $IMAGE"
  docker tag "$LOCAL_IMAGE" "$IMAGE"
fi

DIGEST=""
if $PUSH; then
  echo "[push] $IMAGE"
  docker push "$IMAGE" >/dev/null
  DIGEST="$(curl -sI -H 'Accept: application/vnd.docker.distribution.manifest.v2+json, application/vnd.oci.image.manifest.v1+json, application/vnd.oci.image.index.v1+json, application/vnd.docker.distribution.manifest.list.v2+json' \
    "${SCHEME}://${REGISTRY}/v2/maas/model-inference-worker/manifests/${TAG}" \
    | awk 'BEGIN{IGNORECASE=1} /^docker-content-digest:/{print $2}' | tr -d '\r')"
  if [[ -z "$DIGEST" ]]; then
    echo "[error] 未能从 registry 获取 digest" >&2
    exit 1
  fi
fi

echo "[done] image=$IMAGE"
if [[ -n "$DIGEST" ]]; then
  echo "[done] digest=$DIGEST"
  echo "INFER_GPU_IMAGE=${IMAGE}@${DIGEST}"
fi
