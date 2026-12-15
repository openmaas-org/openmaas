#!/usr/bin/env bash
# 部署/更新 buildkitd（供 image-builder 多架构构建；builder 经 BUILDKIT_HOST 连接）。
#
# 用法：
#   bash deploy/scripts/deploy-buildkitd.sh [--port 1234] [--bind 0.0.0.0] \
#     [--image <ref>] [--registries registry.example.com:15000,host:5000] [--name maas-buildkitd]
#
# 说明：
#   - 需 Docker；`--privileged` 运行（BuildKit 要求）；
#   - 生成 buildkitd.toml：为每个 registry 配置 `http = true`（避免 HTTPS 握手失败）；
#   - 多架构（arm64）依赖宿主 binfmt（qemu）；缺失时执行：
#     docker run --privileged --rm tonistiigi/binfmt --install arm64
#   - 运行后：image-builder 设 MAAS_BUILDER_BACKEND=buildctl 且 BUILDKIT_HOST=tcp://<host>:<port>。
set -euo pipefail

IMAGE="${BUILDKIT_IMAGE:-registry.example.com:15000/public/base/tool/buildkit:buildx-stable-1}"
PORT="${BUILDKIT_PORT:-1234}"
BIND="${BUILDKIT_BIND:-0.0.0.0}"
NAME="${BUILDKIT_NAME:-maas-buildkitd}"
CONFIG_DIR="${BUILDKIT_CONFIG_DIR:-/tmp/maas-buildkit}"
REGISTRIES="${MAAS_INSECURE_REGISTRIES:-registry.example.com:15000}"

while [[ $# -gt 0 ]]; do
  case "$1" in
    --port) PORT="$2"; shift 2;;
    --bind) BIND="$2"; shift 2;;
    --image) IMAGE="$2"; shift 2;;
    --registries) REGISTRIES="$2"; shift 2;;
    --name) NAME="$2"; shift 2;;
    *) echo "unknown arg: $1" >&2; exit 1;;
  esac
done

command -v docker >/dev/null 2>&1 || { echo "[error] 需要 docker" >&2; exit 1; }
mkdir -p "$CONFIG_DIR"
CONFIG="$CONFIG_DIR/buildkitd.toml"
{
  echo "# 由 deploy-buildkitd.sh 生成（HTTP 内网 registry 信任）"
  IFS=',' read -ra arr <<< "$REGISTRIES"
  for r in "${arr[@]}"; do
    r="$(echo "$r" | xargs)"
    [[ -z "$r" ]] && continue
    echo ""
    echo "[registry.\"$r\"]"
    echo "  http = true"
    echo "  insecure = true"
  done
} > "$CONFIG"

echo "[deploy-buildkitd] image=$IMAGE name=$NAME addr=tcp://${BIND}:${PORT} config=$CONFIG"
echo "[deploy-buildkitd] registries=$REGISTRIES"
docker rm -f "$NAME" >/dev/null 2>&1 || true
docker run -d --name "$NAME" --restart unless-stopped --privileged \
  -p "${BIND}:${PORT}:${PORT}" \
  -v "${CONFIG}:/etc/buildkit/buildkitd.toml:ro" \
  "$IMAGE" --addr "tcp://0.0.0.0:${PORT}" --config /etc/buildkit/buildkitd.toml >/dev/null
sleep 3
docker ps --filter "name=^${NAME}$" --format '{{.Names}} | {{.Image}} | {{.Status}}'
echo "[deploy-buildkitd] 完成。builder 侧：MAAS_BUILDER_BACKEND=buildctl BUILDKIT_HOST=tcp://<host>:${PORT}"
