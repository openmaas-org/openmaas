#!/usr/bin/env bash
# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0
#
# 守卫对象存储默认镜像：统一为 Silo（MinIO 兼容）固定标准镜像，禁止回退旧 MinIO 默认镜像。
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
EXPECTED_IMAGE="pgsty/silo:RELEASE.2026-12-16T00-00-00Z"
EXPECTED_DIGEST="sha256:e4c99e238f95c277084ff4ea3d1767cda5cd53739d1405d86f5bb6cfa5022d8f"
OLD_IMAGE="minio/minio:RELEASE.2025-09-07T16-13-09Z"

fail=0
fail_msg() { echo "[FAIL] $*" >&2; fail=$((fail + 1)); }
ok_msg() { echo "[ OK ] $*"; }

check_contains() {
  local file="$1" pattern="$2" label="$3"
  if grep -Fq -- "$pattern" "$ROOT/$file"; then
    ok_msg "$label"
  else
    fail_msg "$file 缺少预期内容：$pattern"
  fi
}

check_contains "deploy/docker-compose/compose/management.yml" \
  "image: \${MINIO_IMAGE:-$EXPECTED_IMAGE}" "Compose 默认镜像为 Silo 固定 tag"
check_contains "deploy/docker-compose/.env.example" \
  "MINIO_IMAGE=$EXPECTED_IMAGE" ".env.example 默认镜像为 Silo"
check_contains "deploy/docker-compose/quickstart.env.example" \
  "MINIO_IMAGE=$EXPECTED_IMAGE" "quickstart.env.example 默认镜像为 Silo"
check_contains "deploy/docker-compose/management/.env.example" \
  "MINIO_IMAGE=$EXPECTED_IMAGE" "management/.env.example 默认镜像为 Silo"
check_contains "deploy/helm/maas/values.yaml" \
  "image: \"$EXPECTED_IMAGE\"" "Helm values 默认镜像为 Silo"
for script in quickstart.sh verify-core-stack.sh verify-pull-batches.sh verify-feature-batches.sh; do
  check_contains "deploy/scripts/$script" \
    "MINIO_IMAGE=\"\${MINIO_IMAGE:-$EXPECTED_IMAGE}\"" "$script 回退默认值为 Silo"
done
check_contains "THIRD_PARTY_NOTICES.md" "$EXPECTED_DIGEST" "第三方声明记录 Silo 镜像摘要"

for file in \
  deploy/docker-compose/compose/management.yml \
  deploy/docker-compose/.env.example \
  deploy/docker-compose/quickstart.env.example \
  deploy/docker-compose/management/.env.example \
  deploy/helm/maas/values.yaml \
  deploy/scripts/quickstart.sh \
  deploy/scripts/verify-core-stack.sh \
  deploy/scripts/verify-pull-batches.sh \
  deploy/scripts/verify-feature-batches.sh; do
  if grep -Fq -- "$OLD_IMAGE" "$ROOT/$file"; then
    fail_msg "$file 仍包含旧 MinIO 默认镜像：$OLD_IMAGE"
  fi
  if grep -Eq 'MINIO_IMAGE=.*(:latest|-distroless)|image:.*(silo|minio).*(:latest|-distroless)' "$ROOT/$file"; then
    fail_msg "$file 使用了 latest 或 distroless 对象存储镜像"
  fi
done

if (( fail > 0 )); then
  echo "[check-object-store-image] FAILED failures=$fail" >&2
  exit 1
fi
echo "[check-object-store-image] OK expected=$EXPECTED_IMAGE"
