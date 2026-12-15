#!/usr/bin/env bash
# 成对部署 buildkitd + image-builder（多架构构建；unix socket；buildkit 受控 privileged）。
#
# 用法：
#   MAAS_TOKEN=<jwt> bash deploy/scripts/deploy-buildkit-pair.sh \
#     --node <nodeId> [--registry registry.example.com:15000] [--control http://localhost:18080] \
#     [--service-url http://192.0.2.10:18092] \
#     [--builder-image maas/image-builder --builder-tag 0.2.8] \
#     [--buildkit-image maas/buildkit --buildkit-tag 0.2.8] \
#     [--socket-dir /run/maas-buildkit] [--data-dir /var/lib/maas-buildkit] [--insecure-registries registry.example.com:15000]
set -euo pipefail

NODE_ID=""; REGISTRY="${MAAS_REGISTRY_URL:-registry.example.com:15000}"; CONTROL="${CONTROL:-http://localhost:18080}"
SERVICE_URL="${IMAGE_URL:-http://192.0.2.10:18092}"; INTERNAL_TOKEN="${MAAS_INTERNAL_TOKEN:-dev-internal-token}"
BUILDER_IMAGE="${MAAS_IMAGE_BUILDER_IMAGE:-maas/image-builder}"; BUILDER_TAG="${MAAS_RELEASE_TAG:-0.2.8}"
BUILDKIT_IMAGE="${MAAS_BUILDKIT_IMAGE:-maas/buildkit}"; BUILDKIT_TAG="${MAAS_BUILDKIT_TAG:-$BUILDER_TAG}"
SOCKET_DIR="${MAAS_BUILDKIT_SOCKET_DIR:-/run/maas-buildkit}"; DATA_DIR="${MAAS_BUILDKIT_DATA_DIR:-/var/lib/maas-buildkit}"
INSECURE="${MAAS_INSECURE_REGISTRIES:-$REGISTRY}"; TENANT="${TENANT:-0}"
# BuildKit GC：保留最近使用/新构建的层，保护 registry 缓存命中率（避免被 GC 清空后全量重建）
GC_KEEP_DURATION="${MAAS_BUILDKIT_GC_KEEP_DURATION:-336h}"   # 14 天
GC_KEEP_BYTES="${MAAS_BUILDKIT_GC_KEEP_BYTES:-60GB}"          # 最近使用的保留量
GC_MAX_BYTES="${MAAS_BUILDKIT_GC_MAX_BYTES:-100GB}"           # 总上限

while [[ $# -gt 0 ]]; do
  case "$1" in
    --node) NODE_ID="$2"; shift 2;;
    --registry) REGISTRY="$2"; shift 2;;
    --control) CONTROL="$2"; shift 2;;
    --service-url) SERVICE_URL="$2"; shift 2;;
    --builder-image) BUILDER_IMAGE="$2"; shift 2;;
    --builder-tag) BUILDER_TAG="$2"; shift 2;;
    --buildkit-image) BUILDKIT_IMAGE="$2"; shift 2;;
    --buildkit-tag) BUILDKIT_TAG="$2"; shift 2;;
    --socket-dir) SOCKET_DIR="$2"; shift 2;;
    --data-dir) DATA_DIR="$2"; shift 2;;
    --insecure-registries) INSECURE="$2"; shift 2;;
    --token) INTERNAL_TOKEN="$2"; shift 2;;
    *) echo "unknown arg: $1" >&2; exit 1;;
  esac
done
[[ -n "$NODE_ID" ]] || { echo "缺少 --node" >&2; exit 1; }
[[ -n "${MAAS_TOKEN:-}" ]] || { echo "缺少 MAAS_TOKEN 环境变量" >&2; exit 1; }

# 本地命名空间（maas/、public/）补全 registry 主机，供节点拉取
qualify() {
  local img="$1"
  local first="${img%%/*}"
  case "$first" in
    *.*|*:*) echo "$img";;
    *) echo "${REGISTRY}/${img}";;
  esac
}
BUILDKIT_IMAGE="$(qualify "$BUILDKIT_IMAGE")"
BUILDER_IMAGE="$(qualify "$BUILDER_IMAGE")"

post_comp() { # $1 = json body
  curl -sS -X POST "${CONTROL}/api/v1/nodes/${NODE_ID}/components" \
    -H "Authorization: Bearer ${MAAS_TOKEN}" -H "X-Tenant-Id: ${TENANT}" \
    -H 'Content-Type: application/json' -d "$1"
}

# 幂等替换：先停掉该节点上运行中的 buildkit/image-builder，避免旧实例退出时删除共享 socket
stop_existing() {
  local role="$1"
  local ids
  ids=$(curl -sS -H "Authorization: Bearer ${MAAS_TOKEN}" -H "X-Tenant-Id: ${TENANT}" \
        "${CONTROL}/api/v1/nodes/${NODE_ID}/components" \
    | python3 -c "
import json,sys
try:
    d=json.load(sys.stdin).get('data')
except Exception:
    d=None
rows = d if isinstance(d,list) else (d or {}).get('records') or []
print(' '.join(str(c.get('componentId')) for c in rows
      if c.get('role')=='$role' and c.get('status') in ('running','deploying','pending','stopping')))
" 2>/dev/null || true)
  for id in $ids; do
    echo "[deploy-buildkit-pair] stop existing $role id=$id"
    curl -sS -X POST "${CONTROL}/api/v1/components/${id}/stop" \
      -H "Authorization: Bearer ${MAAS_TOKEN}" -H "X-Tenant-Id: ${TENANT}" >/dev/null || true
  done
  # 等待停止，避免 socket 删除竞争
  sleep 5
}

stop_existing buildkit
stop_existing image-builder

TS=$(date +%s)
BUILDKIT_BODY=$(python3 - "$NODE_ID" "$BUILDKIT_IMAGE" "$BUILDKIT_TAG" "$SOCKET_DIR" "$DATA_DIR" "$INSECURE" "$TS" "$GC_KEEP_DURATION" "$GC_KEEP_BYTES" "$GC_MAX_BYTES" <<'PY'
import json, sys
node, image, tag, sock, data, insecure, ts, keep_dur, keep_bytes, max_bytes = sys.argv[1:11]
addrs = [r.strip() for r in insecure.split(",") if r.strip()]
toml = "".join(f'[registry."{r}"]\n  http = true\n  insecure = true\n' for r in addrs)
toml += (
    "[worker.oci]\n"
    "  gc = true\n"
    "  [[worker.oci.gcpolicy]]\n"
    f"    keepDuration = \"{keep_dur}\"\n"
    f"    keepBytes = \"{keep_bytes}\"\n"
    "  [[worker.oci.gcpolicy]]\n"
    "    all = true\n"
    f"    keepBytes = \"{max_bytes}\"\n"
)
script = ("cat > /etc/buildkit/buildkitd.toml <<'BKEOF'\n" + toml + "BKEOF\n"
          + "exec buildkitd --addr unix:///run/buildkit/buildkitd.sock "
          + "--root /var/lib/buildkit --config /etc/buildkit/buildkitd.toml")
cmd = ["sh", "-c", script]
print(json.dumps({
  "role": "buildkit",
  "name": f"buildkit-{node}-{ts}",
  "image": image,
  "tag": tag,
  "replicas": 1,
  "env": {"MAAS_INSECURE_REGISTRIES": insecure,
          "MAAS_BUILDKIT_GC_KEEP_DURATION": keep_dur,
          "MAAS_BUILDKIT_GC_KEEP_BYTES": keep_bytes,
          "MAAS_BUILDKIT_GC_MAX_BYTES": max_bytes},
  "volumes": [f"{sock}:/run/buildkit", f"{data}:/var/lib/buildkit"],
  "resources": {"cpu": 2.0, "memory": 4096, "gpuCount": 0},
  "cgroupParent": "maas-build.slice",
  "restartPolicy": "unless-stopped",
  "logLevel": "INFO",
  "command": cmd,
  "privileged": True
}))
PY
)

BUILDER_BODY=$(python3 - "$NODE_ID" "$BUILDER_IMAGE" "$BUILDER_TAG" "$SERVICE_URL" "$INTERNAL_TOKEN" "$REGISTRY" "$SOCKET_DIR" "$TS" <<'PY'
import json, sys
node, image, tag, svc, token, registry, sock, ts = sys.argv[1:9]
print(json.dumps({
  "role": "image-builder",
  "name": f"image-builder-{node}-{ts}",
  "image": image,
  "tag": tag,
  "replicas": 1,
  "env": {
    "MAAS_IMAGE_URL": svc,
    "MAAS_BUILDER_BACKEND": "buildctl",
    "BUILDKIT_HOST": "unix:///run/buildkit/buildkitd.sock",
    "MAAS_BUILDER_NODE_ID": node,
    "MAAS_INTERNAL_TOKEN": token,
    "MAAS_REGISTRY_URL": registry,
    "MAAS_BUILDER_WORK_DIR": "/tmp/maas-image-builder"
  },
  "volumes": ["/var/run/docker.sock:/var/run/docker.sock", f"{sock}:/run/buildkit"],
  "resources": {"cpu": 2.0, "memory": 2048, "gpuCount": 0},
  "cgroupParent": "maas-build.slice",
  "restartPolicy": "unless-stopped",
  "logLevel": "INFO"
}))
PY
)

echo "[deploy-buildkit-pair] node=$NODE_ID buildkit=${BUILDKIT_IMAGE}:${BUILDKIT_TAG} builder=${BUILDER_IMAGE}:${BUILDER_TAG} socket=${SOCKET_DIR}/buildkitd.sock"
echo "[deploy-buildkit-pair] buildkit:"; post_comp "$BUILDKIT_BODY" | head -c 300; echo
echo "[deploy-buildkit-pair] builder:"; post_comp "$BUILDER_BODY" | head -c 300; echo
echo "[deploy-buildkit-pair] 完成（需节点注册 qemu/binfmt 以支持 arm64 交叉构建）"
