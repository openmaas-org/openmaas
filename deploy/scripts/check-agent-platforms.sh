#!/usr/bin/env bash
# 校验 MAAS_AGENT_IMAGE 是否为 amd64+arm64 多架构镜像（发布/升级前守卫）。
# 用法：bash deploy/scripts/check-agent-platforms.sh [image:tag]
#   默认读取 MAAS_AGENT_IMAGE 或 deploy/docker-compose/.env.example。
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
IMAGE="${1:-${MAAS_AGENT_IMAGE:-}}"
if [[ -z "$IMAGE" ]]; then
  IMAGE="$(grep -E '^MAAS_AGENT_IMAGE=' "$ROOT/deploy/docker-compose/.env.example" | head -1 | cut -d= -f2-)"
fi
[[ -n "$IMAGE" ]] || { echo "[check-agent-platforms] 未配置 MAAS_AGENT_IMAGE" >&2; exit 2; }
REF="${IMAGE#http://}"; REF="${REF#https://}"
if [[ "$REF" != */* ]]; then
  REF="${MAAS_REGISTRY_PUBLIC_URL:-registry.example.com:15000}/${REF}"
fi
HOST="${REF%%/*}"; REST="${REF#*/}"
if [[ "$REST" == *"@"* ]]; then
  REPO="${REST%%@*}"
  [[ "$REPO" == *:* ]] && REPO="${REPO%:*}"
  TAG="${REST##*@}"
else
  TAG="${REST##*:}"; REPO="${REST%:*}"
fi
curl -fsS -H 'Accept: application/vnd.oci.image.index.v1+json, application/vnd.docker.distribution.manifest.list.v2+json' \
  "${MAAS_REGISTRY_SCHEME:-http}://${HOST}/v2/${REPO}/manifests/${TAG}" > /tmp/maas_agent_manifest.json
python3 - /tmp/maas_agent_manifest.json "$IMAGE" <<'PY'
import json, sys
doc = json.load(open(sys.argv[1]))
platforms = {(m.get("platform") or {}).get("architecture") for m in doc.get("manifests", [])}
missing = [a for a in ("amd64", "arm64") if a not in platforms]
if missing:
    print(f"[check-agent-platforms] FAIL {sys.argv[2]} 缺少架构: {','.join(missing)}", file=sys.stderr)
    sys.exit(1)
print(f"[check-agent-platforms] OK {sys.argv[2]} (amd64+arm64)")
PY
