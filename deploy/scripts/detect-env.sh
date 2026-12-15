#!/usr/bin/env bash
# =============================================================
# detect-env.sh —— 探测硬件/驱动/运行时，输出部署建议
# 用法：bash detect-env.sh [--json]
# 输出：GPU 厂商、驱动、ROCm/CUDA、Python、Docker、磁盘/内存、建议基础镜像与 pip 源
# =============================================================
set -euo pipefail

JSON=false
[[ "${1:-}" == "--json" ]] && JSON=true

have() { command -v "$1" >/dev/null 2>&1; }

# ---------- GPU 探测 ----------
VENDOR="none"; GPU_NAME=""; GPU_COUNT=0; DRIVER=""; ROCM=""; CUDA=""
if have nvidia-smi; then
  VENDOR="nvidia"
  GPU_COUNT=$(nvidia-smi --query-gpu=name --format=csv,noheader 2>/dev/null | wc -l | tr -d ' ')
  GPU_NAME=$(nvidia-smi --query-gpu=name --format=csv,noheader 2>/dev/null | head -1)
  DRIVER=$(nvidia-smi --query-gpu=driver_version --format=csv,noheader 2>/dev/null | head -1)
  CUDA=$(nvidia-smi --query-gpu=cuda_version --format=csv,noheader 2>/dev/null | head -1)
elif have rocm-smi || [[ -d /opt/rocm ]]; then
  VENDOR="amd"
  # 仅统计真实 GPU（含 mem_info_vram_total 的卡；排除 card0-DP-* 等连接器）
  GPU_COUNT=0
  for dev in /sys/class/drm/card[0-9]*/device; do
    [[ -r "$dev/mem_info_vram_total" ]] && GPU_COUNT=$((GPU_COUNT + 1))
  done
  GPU_NAME=""
  for dev in /sys/class/drm/card[0-9]*/device; do
    if [[ -r "$dev/product_name" ]]; then
      GPU_NAME=$(tr -d '\0' < "$dev/product_name" 2>/dev/null || true)
      [[ -n "$GPU_NAME" ]] && break
    fi
  done
  [[ -z "$GPU_NAME" ]] && GPU_NAME="AMD GPU"
  DRIVER=$(cat /sys/module/amdgpu/version 2>/dev/null || dkms status amdgpu 2>/dev/null | head -1 || echo "")
  if [[ -z "$ROCM" ]]; then
    for f in /opt/rocm/.info/version /opt/rocm/.info/version-*; do
      [[ -r "$f" ]] && { ROCM=$(cat "$f"); break; }
    done
  fi
fi

# ---------- 运行时/系统 ----------
PYTHON=$(python3 --version 2>/dev/null | awk '{print $2}' || echo "")
DOCKER=$(docker --version 2>/dev/null | awk '{print $3}' | tr -d ',' || echo "")
DISK_FREE=$(df -BG --output=avail / 2>/dev/null | tail -1 | tr -dc '0-9' || echo "0")
MEM_TOTAL=$(awk '/MemTotal/{printf "%d", $2/1024}' /proc/meminfo 2>/dev/null || echo "0")

# ---------- 建议 ----------
case "$VENDOR" in
  nvidia) BASE_IMAGE="nvidia/cuda:12.4.1-cudnn-runtime-ubuntu22.04" ;;
  amd)    BASE_IMAGE="rocm/dev-ubuntu-22.04:latest" ;;
  *)      BASE_IMAGE="python:3.12-slim" ;;
esac
PIP_INDEX="${PIP_INDEX_URL:-https://pypi.tuna.tsinghua.edu.cn/simple}"

if $JSON; then
  cat <<EOF
{"vendor":"$VENDOR","gpuName":"$GPU_NAME","gpuCount":$GPU_COUNT,"driver":"$DRIVER",
 "rocm":"$ROCM","cuda":"$CUDA","python":"$PYTHON","docker":"$DOCKER",
 "diskFreeGB":$DISK_FREE,"memTotalMB":$MEM_TOTAL,
 "suggestBaseImage":"$BASE_IMAGE","suggestPipIndex":"$PIP_INDEX"}
EOF
else
  cat <<EOF
================ 环境探测 ================
GPU 厂商     : $VENDOR
GPU 型号     : $GPU_NAME
GPU 数量     : $GPU_COUNT
驱动版本     : $DRIVER
ROCm / CUDA  : ${ROCM:-$CUDA}
Python       : $PYTHON
Docker       : $DOCKER
磁盘可用(GB) : $DISK_FREE
内存(MB)     : $MEM_TOTAL
------------------------------------------
建议基础镜像 : $BASE_IMAGE
建议 pip 源  : $PIP_INDEX
==========================================
EOF
fi
