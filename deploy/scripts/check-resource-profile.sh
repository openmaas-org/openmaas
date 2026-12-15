#!/usr/bin/env bash
# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0
#
# 开源部署资源 profile preflight（P0 运维收口）。
#
# 用法：
#   bash deploy/scripts/check-resource-profile.sh
#   MAAS_RESOURCE_PROFILE=standard bash deploy/scripts/check-resource-profile.sh
#
# dev：不足只告警；standard/production：不满足要求直接失败。

set -euo pipefail

PROFILE="${MAAS_RESOURCE_PROFILE:-dev}"
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
case "$PROFILE" in
  dev|standard|production|edge) ;;
  *) echo "ERROR: MAAS_RESOURCE_PROFILE 只能是 dev|standard|production|edge，当前=$PROFILE" >&2; exit 1;;
esac

CPU="$(nproc 2>/dev/null || echo 0)"
MEM_GIB="$(awk '/MemTotal/{printf "%d", $2/1024/1024}' /proc/meminfo 2>/dev/null || echo 0)"
DISK_GIB="$(df -BG / 2>/dev/null | awk 'NR==2{gsub(/G/,"",$4); print $4}' || echo 0)"
fail=0
warn=0
note() { echo "[RESOURCE PROFILE] $*"; }
bad() { echo "[FAIL] $*" >&2; fail=1; }
warn_msg() { echo "[WARN] $*" >&2; warn=1; }

note "profile=$PROFILE cpu=${CPU}C mem=${MEM_GIB}GiB disk=${DISK_GIB}GiB"

if [[ -r /sys/fs/cgroup/cgroup.controllers ]]; then
  note "cgroup v2 detected"
else
  bad "未检测到 cgroup v2；无法使用 systemd slice 资源隔离"
fi

if command -v docker >/dev/null 2>&1; then
  driver="$(docker info --format '{{.CgroupDriver}}' 2>/dev/null || true)"
  [[ "$driver" == "systemd" ]] || bad "Docker cgroup driver=$driver（建议 systemd）"
else
  bad "docker 不可用"
fi

# profile 最低资源
case "$PROFILE" in
  dev) min_cpu=8; min_mem=16; min_disk=50;;
  standard) min_cpu=16; min_mem=32; min_disk=100;;
  production) min_cpu=16; min_mem=32; min_disk=100;;
  edge) min_cpu=4; min_mem=8; min_disk=20;;
esac
if (( CPU < min_cpu )); then
  if [[ "$PROFILE" == "dev" ]]; then warn_msg "CPU ${CPU} < 建议 ${min_cpu}"; else bad "CPU ${CPU} < ${min_cpu}"; fi
fi
if (( MEM_GIB < min_mem )); then
  if [[ "$PROFILE" == "dev" ]]; then warn_msg "内存 ${MEM_GIB}GiB < 建议 ${min_mem}GiB"; else bad "内存 ${MEM_GIB}GiB < ${min_mem}GiB"; fi
fi
if (( DISK_GIB < min_disk )); then
  if [[ "$PROFILE" == "dev" ]]; then warn_msg "磁盘 ${DISK_GIB}GiB < 建议 ${min_disk}GiB"; else bad "磁盘 ${DISK_GIB}GiB < ${min_disk}GiB"; fi
fi

# slice 检查
for slice in maas-critical.slice maas-online.slice maas-batch.slice maas-build.slice; do
  if systemctl list-unit-files "$slice" >/dev/null 2>&1 && systemctl is-active --quiet "$slice"; then
    note "$slice active"
  else
    if [[ "$PROFILE" == "dev" ]]; then warn_msg "$slice 未安装/未启动"; else bad "$slice 未安装/未启动"; fi
  fi
done

# .env.example 必须包含资源治理配置
for key in MAAS_RESOURCE_PROFILE MAAS_TRAINING_ADMISSION_CONTROL_CPU MAAS_TRAINING_ADMISSION_DISK_MIN_FREE_MIB; do
  if ! grep -qE "^${key}=" "$ROOT/deploy/docker-compose/.env.example"; then
    bad ".env.example 缺少 $key"
  fi
done

if [[ "$PROFILE" == "dev" ]]; then
  note "dev profile：逻辑隔离，共享故障域，不适用生产"
fi
if (( fail > 0 )); then
  echo "[check-resource-profile] FAILED" >&2
  exit 1
fi
if (( warn > 0 )); then
  echo "[check-resource-profile] PASSED with warnings"
else
  echo "[check-resource-profile] OK"
fi
