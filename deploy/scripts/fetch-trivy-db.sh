#!/usr/bin/env bash
# 解包 aquasec/trivy-db 到 .trivy-db/（供 Dockerfile.security 内置离线漏洞库）
set -euo pipefail
DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
OUT="$DIR/.trivy-db"; TMP="$(mktemp -d)"
docker pull aquasec/trivy-db:2 >/dev/null
docker save aquasec/trivy-db:2 -o "$TMP/db.tar"
tar xf "$TMP/db.tar" -C "$TMP"
mkdir -p "$OUT"
for l in "$TMP"/blobs/sha256/*; do
  if tar tf "$l" 2>/dev/null | grep -q '^trivy.db$'; then tar xf "$l" -C "$OUT" trivy.db metadata.json; break; fi
done
rm -rf "$TMP"
echo "[trivy-db] extracted to $OUT"
