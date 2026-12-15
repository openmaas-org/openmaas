#!/usr/bin/env bash
# =============================================================
# check-public-release.sh —— 公开源码树发布前检查
# 用法：bash deploy/scripts/check-public-release.sh [target-dir]
# 默认检查 release/stage。
# 说明：只读检查，不修改文件。
# =============================================================
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
TARGET="${1:-$ROOT/release/stage}"
FAILURES=0
WARNINGS=0

fail() { echo "[FAIL] $*"; FAILURES=$((FAILURES + 1)); }
warn() { echo "[WARN] $*"; WARNINGS=$((WARNINGS + 1)); }

if [[ ! -d "$TARGET" ]]; then
  echo "[error] target not found: $TARGET" >&2
  exit 2
fi

echo "[check] target=$TARGET"

required=(
  LICENSE NOTICE README.md QUICKSTART.md CONTRIBUTING.md SECURITY.md
  CHANGELOG.md ARCHITECTURE.md .env.example pom.xml
)
for f in "${required[@]}"; do
  [[ -f "$TARGET/$f" ]] || fail "missing root file: $f"
done

forbidden=(
  AGENTS.md PLAN.md REPO_STRATEGY.md SECRETS_CHECKLIST.md
  docs/plan docs/records docs/test-reports docs/poc docs/exceptions
  openspec quality private tmp release
  deploy/offline deploy/images/spec-templates deploy/docker-compose/docker_data
  e2e/perf e2e/pipeline e2e/node_modules
)
for p in "${forbidden[@]}"; do
  [[ -e "$TARGET/$p" ]] && fail "forbidden path present: $p"
done

# 真实内网地址残留
grep -RIn --exclude-dir=.git -E \
  '192\.168\.|10\.8\.0\.30|minio\.maas\.internal|web\.maas\.internal' \
  "$TARGET" 2>/dev/null | grep -v 'startsWith("192.168.")' >/tmp/public-release-ip.txt || true
if [[ -s /tmp/public-release-ip.txt ]]; then
  fail "internal address references found"
  head -30 /tmp/public-release-ip.txt
fi

# 明显私钥
grep -RIn --exclude-dir=.git -E \
  'BEGIN (RSA |EC |OPENSSH )?PRIVATE KEY|AKIA[0-9A-Z]{16}' \
  "$TARGET" >/tmp/public-release-secret.txt 2>/dev/null || true
if [[ -s /tmp/public-release-secret.txt ]]; then
  fail "possible private key or cloud access key found"
  head -20 /tmp/public-release-secret.txt
fi

# 模型权重
weights=$(find "$TARGET" -type f \
  \( -name '*.safetensors' -o -name '*.gguf' -o -name '*.bin' \
     -o -name '*.pt' -o -name '*.pth' -o -name '*.ckpt' \) \
  ! -name 'Dockerfile.*' -print)
if [[ -n "$weights" ]]; then
  fail "model weight files present"
  printf '%s\n' "$weights" | head -20
fi

# 大文件
large=$(find "$TARGET" -type f -size +20M -print)
if [[ -n "$large" ]]; then
  warn "files >20MB present"
  printf '%s\n' "$large" | head -20
fi

# .env 实际文件
envs=$(find "$TARGET" -type f -name '.env' -o -type f -name '.env.*' ! -name '.env.example')
if [[ -n "$envs" ]]; then
  fail "real .env files present"
  printf '%s\n' "$envs" | head -20
fi

# 开发默认值提示
if grep -RIn --exclude-dir=.git -E 'minioadmin|dev-bootstrap-token|dev-internal-token' "$TARGET" >/tmp/public-release-defaults.txt 2>/dev/null; then
  warn "development default credentials/tokens found; review before publishing"
  head -10 /tmp/public-release-defaults.txt
fi

rm -f /tmp/public-release-ip.txt /tmp/public-release-secret.txt /tmp/public-release-defaults.txt

if [[ "$FAILURES" -gt 0 ]]; then
  echo "[check] FAILED failures=$FAILURES warnings=$WARNINGS"
  exit 1
fi
echo "[check] OK warnings=$WARNINGS"
