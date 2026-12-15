#!/usr/bin/env bash
# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0
#
# 校验本地 deploy/docker-compose/.env 的配置项是否都在 .env.example 中有占位。
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
ENV_FILE="$ROOT/deploy/docker-compose/.env"
EXAMPLE_FILE="$ROOT/deploy/docker-compose/.env.example"

if [[ ! -f "$ENV_FILE" ]]; then
  echo "skip: $ENV_FILE not found"
  exit 0
fi

keys() {
  sed -n -E 's/^[[:space:]]*([A-Za-z_][A-Za-z0-9_]*)=.*/\1/p' "$1" | sort -u
}

missing="$(comm -23 <(keys "$ENV_FILE") <(keys "$EXAMPLE_FILE") || true)"
if [[ -n "$missing" ]]; then
  echo "missing keys in .env.example:"
  echo "$missing"
  exit 1
fi
echo "ok: .env keys covered by .env.example"
