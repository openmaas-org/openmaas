#!/usr/bin/env bash
# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0
#
# 构建并发布 AMD 训练运行时镜像（ROCm / linux-amd64）。
# 用法：bash deploy/scripts/build-trainer-amd.sh [tag] [--registry host:port]
# 注意：ROCm 基础镜像目前仅 amd64；arm64 AMD 节点需另建底座并单独验证。
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
TAG="${1:-0.2.11}"
REGISTRY="${MAAS_REGISTRY_PUBLIC_URL:-registry.example.com:15000}"
if [[ "${1:-}" == --registry ]]; then TAG="${2:?tag}"; REGISTRY="${3:?registry}"; elif [[ "${2:-}" == --registry ]]; then REGISTRY="${3:?registry}"; fi
bash "$ROOT/deploy/scripts/build-components.sh" --role model-trainer --tag "$TAG" \
  --base-vendor amd --platform linux/amd64 --registry "$REGISTRY" --push
