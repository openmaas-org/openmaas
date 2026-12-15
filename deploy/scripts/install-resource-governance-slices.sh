#!/usr/bin/env bash
# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0
#
# 安装 P0.1 资源治理 systemd slice。
# 只创建/更新 slice，不重启任何业务容器。
#
# 用法：
#   sudo bash deploy/scripts/install-resource-governance-slices.sh
#   sudo bash deploy/scripts/install-resource-governance-slices.sh --dry-run

set -euo pipefail

DRY_RUN=false
if [[ "${1:-}" == "--dry-run" ]]; then
  DRY_RUN=true
fi

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
SRC_DIR="$ROOT_DIR/deploy/systemd"
DST_DIR="/etc/systemd/system"
SLICES=(
  maas-critical.slice
  maas-online.slice
  maas-batch.slice
  maas-build.slice
)

if ! command -v systemctl >/dev/null 2>&1; then
  echo "ERROR: systemctl 不可用；当前系统不支持 systemd slice" >&2
  exit 1
fi

if [[ ! -d /sys/fs/cgroup ]]; then
  echo "ERROR: cgroup 文件系统不可用" >&2
  exit 1
fi

if [[ -r /sys/fs/cgroup/cgroup.controllers ]]; then
  echo "INFO: cgroup v2 detected"
else
  echo "WARN: 未检测到 cgroup v2；systemd slice 能力可能不完整"
fi

if [[ "$DRY_RUN" == "true" ]]; then
  echo "DRY-RUN: 将安装以下文件到 $DST_DIR"
  for slice in "${SLICES[@]}"; do
    echo "  $SRC_DIR/$slice -> $DST_DIR/$slice"
  done
  echo "DRY-RUN: systemctl daemon-reload; systemctl start ${SLICES[*]}"
  exit 0
fi

if [[ "$(id -u)" -ne 0 ]]; then
  echo "ERROR: 需要 root 权限安装 systemd slice" >&2
  exit 1
fi

for slice in "${SLICES[@]}"; do
  if [[ ! -f "$SRC_DIR/$slice" ]]; then
    echo "ERROR: 缺少 $SRC_DIR/$slice" >&2
    exit 1
  fi
  install -m 0644 "$SRC_DIR/$slice" "$DST_DIR/$slice"
  echo "OK: installed $slice"
done

systemctl daemon-reload
systemctl start "${SLICES[@]}"

echo
echo "Slice 状态："
for slice in "${SLICES[@]}"; do
  systemctl show "$slice" \
    --property Id,ActiveState,CPUWeight,MemoryMin,MemoryMax,IOWeight,AllowedCPUs \
    --no-pager || true
  echo
done

echo "完成。下一步：在维护窗口应用 Compose 覆盖层，并观察管理面。"
