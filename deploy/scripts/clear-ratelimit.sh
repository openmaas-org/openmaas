#!/usr/bin/env bash
# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0
#
# 清理网关 Redis 限流键（应急恢复：节点因 429 离线）。
# 用法：
#   deploy/scripts/clear-ratelimit.sh [--pattern 'maas:rl:*'] [--container maas-redis] [--dry-run]
# 说明：默认清理全部限流键；--dry-run 仅统计不删除。
set -euo pipefail

PATTERN='maas:rl:*'
CONTAINER='maas-redis'
DRY_RUN=0

while [[ $# -gt 0 ]]; do
  case "$1" in
    --pattern) PATTERN="$2"; shift 2 ;;
    --container) CONTAINER="$2"; shift 2 ;;
    --dry-run) DRY_RUN=1; shift ;;
    -h|--help) grep '^#' "$0" | sed 's/^# \{0,1\}//'; exit 0 ;;
    *) echo "[error] 未知参数: $1" >&2; exit 1 ;;
  esac
done

redis() { docker exec -i "$CONTAINER" redis-cli "$@"; }

if ! docker ps --format '{{.Names}}' | grep -qx "$CONTAINER"; then
  echo "[error] 未找到容器 $CONTAINER（可用 --container 指定）" >&2
  exit 1
fi

mapfile -t KEYS < <(redis --scan --pattern "$PATTERN" 2>/dev/null || true)
echo "[info] pattern=$PATTERN 命中 ${#KEYS[@]} 个键"
if [[ ${#KEYS[@]} -eq 0 ]]; then
  echo "[info] 无需清理"
  exit 0
fi

if [[ "$DRY_RUN" == "1" ]]; then
  printf '%s\n' "${KEYS[@]}"
  echo "[dry-run] 未删除（去掉 --dry-run 执行）"
  exit 0
fi

DELETED=0
for k in "${KEYS[@]}"; do
  redis del "$k" >/dev/null && DELETED=$((DELETED + 1))
done
echo "[done] 已删除 $DELETED 个限流键；等待节点重连（约 30s）"
