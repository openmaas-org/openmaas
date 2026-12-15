#!/usr/bin/env bash
# 部署 image-builder 组件到指定节点（经 node-service 组件接口）。
# 用法：
#   MAAS_TOKEN=<jwt> bash deploy/scripts/deploy-image-builder.sh \
#     --node 9c06c0cc55fb --image <registry>/maas/image-builder:<tag> \
#     --backend docker-api --registry registry.example.com:15000 \
#     --service-url http://192.0.2.10:18092 --inspect \
#     [--token dev-internal-token] [--control http://localhost:18080]
#
# 说明：
#   --backend  docker-api（默认，经 docker.sock，无需 CLI）| docker（需镜像含 CLI）| buildctl | dry-run
#   --registry 本地 registry 地址（push 用；默认取 MAAS_REGISTRY_URL 环境变量）
#   --inspect  启用内容扫描 worker（需 maas/image-builder:*-sec 含 trivy）
set -euo pipefail

NODE_ID=""; IMAGE="${MAAS_IMAGE_BUILDER_IMAGE:-maas/image-builder:${MAAS_RELEASE_TAG:-latest}}"; TAG=""; BACKEND="docker-api"
REGISTRY="${MAAS_REGISTRY_URL:-}"; INSPECT="false"; BUILDKIT_HOST="${BUILDKIT_HOST:-}"; BACKEND_SET="false"
SERVICE_URL="http://localhost:18092"; INTERNAL_TOKEN="${MAAS_INTERNAL_TOKEN:-}"; CONTROL="${CONTROL:-http://localhost:18080}"
IMAGE_URL="${IMAGE_URL:-}"
TENANT="${TENANT:-0}"; CPU="${CPU:-2}"; MEMORY_MIB="${MEMORY_MIB:-2048}"

while [[ $# -gt 0 ]]; do
  case "$1" in
    --node) NODE_ID="$2"; shift 2;;
    --image) IMAGE="$2"; shift 2;;
    --tag) TAG="$2"; shift 2;;
    --backend) BACKEND="$2"; BACKEND_SET="true"; shift 2;;
    --buildkit-host) BUILDKIT_HOST="$2"; shift 2;;
    --registry) REGISTRY="$2"; shift 2;;
    --inspect) INSPECT="true"; shift;;
    --service-url) SERVICE_URL="$2"; shift 2;;
    --image-url) IMAGE_URL="$2"; shift 2;;
    --token) INTERNAL_TOKEN="$2"; shift 2;;
    --control) CONTROL="$2"; shift 2;;
    *) echo "unknown arg: $1"; exit 1;;
  esac
done

# 多架构：指定 buildkitd 时默认切 buildctl 后端（未显式指定 backend 时）
if [[ -n "$BUILDKIT_HOST" && "$BACKEND_SET" == "false" ]]; then
  BACKEND="buildctl"
fi

[[ -z "$NODE_ID" ]] && { echo "缺少 --node"; exit 1; }
[[ -z "${MAAS_TOKEN:-}" ]] && { echo "缺少 MAAS_TOKEN 环境变量"; exit 1; }

# 拆分为 image/tag（若未显式给 tag）
if [[ "$IMAGE" == *:* ]]; then
  IMG_NAME="${IMAGE%:*}"; IMG_TAG="${IMAGE##*:}"
else
  IMG_NAME="$IMAGE"; IMG_TAG="${TAG:-latest}"
fi

BODY=$(python3 - "$NODE_ID" "$IMG_NAME" "$IMG_TAG" "$BACKEND" "${IMAGE_URL:-$SERVICE_URL}" "$INTERNAL_TOKEN" "$CPU" "$MEMORY_MIB" "$REGISTRY" "$INSPECT" "$BUILDKIT_HOST" <<'PY'
import json, sys
import time
node, image, tag, backend, svc, token, cpu, mem, registry, inspect, buildkit = sys.argv[1:12]
name = f"image-builder-{node}-{int(time.time())}"
print(json.dumps({
  "role": "image-builder",
  "name": name,
  "image": image,
  "tag": tag,
  "replicas": 1,
  "env": {
    "MAAS_IMAGE_URL": svc,
    "MAAS_BUILDER_BACKEND": backend,
    "MAAS_BUILDER_NODE_ID": node,
    "MAAS_INTERNAL_TOKEN": token,
    "MAAS_REGISTRY_URL": registry,
    "MAAS_BUILDER_INSPECT": inspect,
    "MAAS_BUILDER_WORK_DIR": "/tmp/maas-image-builder",
    "BUILDKIT_HOST": buildkit
  },
  "volumes": ["/var/run/docker.sock:/var/run/docker.sock"],
  "resources": {"cpu": float(cpu), "memory": int(mem), "gpuCount": 0},
  "cgroupParent": "maas-build.slice",
  "restartPolicy": "unless-stopped",
  "logLevel": "INFO"
}))
PY
)

echo "[deploy-image-builder] node=$NODE_ID image=$IMG_NAME:$IMG_TAG backend=$BACKEND registry=$REGISTRY inspect=$INSPECT buildkitHost=${BUILDKIT_HOST:-<none>}"
curl -sS -X POST "${CONTROL}/api/v1/nodes/${NODE_ID}/components" \
  -H "Authorization: Bearer ${MAAS_TOKEN}" -H "X-Tenant-Id: ${TENANT}" \
  -H 'Content-Type: application/json' -d "$BODY"
echo
