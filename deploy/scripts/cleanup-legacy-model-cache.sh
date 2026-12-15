#!/usr/bin/env bash
# =============================================================
# cleanup-legacy-model-cache.sh —— 清理旧 endpoint 隔离缓存目录
#
# 旧布局：/data/models/<tenant>/<endpoint_id>/{base,lora}
# 新布局：/data/models/cache/v1/{base,lora}/...
#
# 用法：
#   bash deploy/scripts/cleanup-legacy-model-cache.sh --dry-run
#   bash deploy/scripts/cleanup-legacy-model-cache.sh --yes
# =============================================================
set -euo pipefail
CONTAINER="${MAAS_INFERENCE_WORKER:-maas-model-inference-worker}"
DRY_RUN=true

while [[ $# -gt 0 ]]; do
  case "$1" in
    --dry-run) DRY_RUN=true; shift;;
    --yes) DRY_RUN=false; shift;;
    -h|--help) sed -n '2,13p' "$0"; exit 0;;
    *) echo "unknown arg: $1" >&2; exit 1;;
  esac
done

echo "[cleanup] container=${CONTAINER} dryRun=${DRY_RUN}"
echo "[cleanup] retained: /data/models/cache"

docker exec "$CONTAINER" sh -c '
  set -eu
  if [ ! -d /data/models ]; then echo "no /data/models"; exit 0; fi
  if [ "'"$DRY_RUN"'" = "true" ]; then
    echo "[cleanup] candidates:"
    find /data/models -mindepth 1 -maxdepth 1 -type d ! -name cache -printf "  %p\n"
    du -sh /data/models/* 2>/dev/null | grep -v "/cache" || true
  else
    find /data/models -mindepth 1 -maxdepth 1 -type d ! -name cache -exec rm -rf {} +
    echo "[cleanup] done"
  fi
'
