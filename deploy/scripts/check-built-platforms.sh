#!/usr/bin/env bash
# 发布校验：构建产物实际 platforms 是否等于 spec 声明（不相等则阻断发布）。
# 用法：CONTROL=http://localhost:18080 MAAS_TOKEN=<jwt> bash deploy/scripts/check-built-platforms.sh <buildId>
set -euo pipefail
BUILD_ID="${1:-}"
CONTROL="${CONTROL:-http://localhost:18080}"
: "${MAAS_TOKEN:?需要 MAAS_TOKEN（admin JWT）}"
[[ -n "$BUILD_ID" ]] || { echo "用法: bash deploy/scripts/check-built-platforms.sh <buildId>" >&2; exit 2; }

spec=$(curl -s "${CONTROL}/api/v1/images/builds/${BUILD_ID}/spec" -H "Authorization: Bearer ${MAAS_TOKEN}")
art=$(curl -s "${CONTROL}/api/v1/images/builds/${BUILD_ID}/artifact" -H "Authorization: Bearer ${MAAS_TOKEN}")

python3 - "$spec" "$art" <<'PY'
import json, sys
spec = json.loads(sys.argv[1]).get("data", {})
art = json.loads(sys.argv[2]).get("data", {})
s = spec.get("specJson") or spec
if isinstance(s, str):
    s = json.loads(s)
inner = (s.get("spec") or s)
declared = sorted((inner.get("platforms") or []))
actual = sorted(art.get("platforms") or [])
print("declared:", declared, "actual:", actual)
if not actual:
    print("[check-built-platforms] 产物未上报 platforms（继续）")
    sys.exit(0)
if declared != actual:
    print("[check-built-platforms] 声明与产物不一致 -> 阻断发布", file=sys.stderr)
    sys.exit(1)
print("[check-built-platforms] OK")
PY
