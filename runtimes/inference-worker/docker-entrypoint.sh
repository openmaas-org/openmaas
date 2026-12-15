#!/usr/bin/env bash
# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0
#
# 推理 worker 入口：把 stdout/stderr tee 到文件，供 worker tailer 采集 vLLM 子进程日志。
# 原始输出仍写入容器日志，不影响 docker logs。

set -euo pipefail

LOG_FILE="${MAAS_LOG_FILE:-/var/log/maas/inference-worker.log}"
CAPTURE="${MAAS_CAPTURE_CHILD_LOGS:-true}"

stamp_stream() {
  while IFS= read -r line; do
    case "$line" in
      [0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9]*)
        printf '%s\n' "$line"
        ;;
      *)
        printf '%s %s\n' "$(date '+%Y-%m-%d %H:%M:%S')" "$line"
        ;;
    esac
  done
}

if [ "$CAPTURE" = "true" ]; then
  mkdir -p "$(dirname "$LOG_FILE")"
  touch "$LOG_FILE"
  # 文件保留原始行供 log_tailer 处理；容器 stdout 统一补完整时间戳
  exec > >(tee -a "$LOG_FILE" | stamp_stream) 2>&1
fi

exec "$@"
