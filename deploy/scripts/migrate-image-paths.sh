#!/usr/bin/env bash
# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0
#
# 镜像路径命名迁移（旧 → 新）：基于 registry 目录枚举 + skopeo 复制。
#   基础缓存： maas/base/<name>:<tag>  → public/base/<category>/<name>:<tag>
#   平台基座： maas/base:<flavor>-latest → maas/flavor/<flavor>:latest
#   构建产物： private/local/<name>:<tag> → private/<tenantId>/<name>:<tag>
#
# 用法：
#   deploy/scripts/migrate-image-paths.sh --registry registry.example.com:15000 [--tenant 0] [--dry-run] [--yes]
#   MAAS_TOKEN=... deploy/scripts/migrate-image-paths.sh --relocate-api [--dry-run] [--prune-old]  # 服务端原地迁移（推荐）
# 说明：
#   - 需要 skopeo（缺失时报错并给出安装提示）；HTTP registry 自动 --src/dest-tls-verify=false。
#   - 默认仅打印计划；--yes 才执行复制；--dry-run 亦仅打印。
set -euo pipefail

REGISTRY=""
TENANT=""
DRY_RUN=0
YES=0
RELOCATE_API=0
PRUNE_OLD=0
API_BASE="${MAAS_API_BASE:-http://localhost:18080}"
while [[ $# -gt 0 ]]; do
  case "$1" in
    --registry) REGISTRY="$2"; shift 2 ;;
    --tenant) TENANT="$2"; shift 2 ;;
    --dry-run) DRY_RUN=1; shift ;;
    --yes) YES=1; shift ;;
    --relocate-api) RELOCATE_API=1; shift ;;
    --prune-old) PRUNE_OLD=1; shift ;;
    -h|--help) grep '^#' "$0" | sed 's/^# \{0,1\}//'; exit 0 ;;
    *) echo "[error] 未知参数: $1" >&2; exit 1 ;;
  esac
done

# 优先：调用服务端原地迁移（无需 skopeo、不重下，保留 digest）
if [[ "$RELOCATE_API" == "1" ]]; then
  [[ -n "${MAAS_TOKEN:-}" ]] || { echo "[error] --relocate-api 需设置 MAAS_TOKEN" >&2; exit 1; }
  echo "[relocate-api] POST ${API_BASE}/api/v1/images/base-images/relocate-all"
  curl -fsS -X POST "${API_BASE}/api/v1/images/base-images/relocate-all" \
    -H "Authorization: Bearer ${MAAS_TOKEN}" -H 'Content-Type: application/json' \
    -d "{\"dryRun\": $([[ "$DRY_RUN" == "1" ]] && echo true || echo false), \"pruneOld\": $([[ "$PRUNE_OLD" == "1" ]] && echo true || echo false)}"
  echo
  exit 0
fi

[[ -n "$REGISTRY" ]] || { echo "[error] 需 --registry <host:port>" >&2; exit 1; }
command -v skopeo >/dev/null 2>&1 || { echo "[error] 未安装 skopeo（apt/yum install skopeo）" >&2; exit 1; }

BASE="http://${REGISTRY}"
copy() { # copy <src-repo:tag> <dst-repo:tag>
  local src="$1" dst="$2"
  if [[ "$DRY_RUN" == "1" || "$YES" != "1" ]]; then
    echo "skopeo copy --all docker://${REGISTRY}/${src} docker://${REGISTRY}/${dst}"
    return 0
  fi
  echo "[copy] ${src} -> ${dst}"
  skopeo copy --all --src-tls-verify=false --dest-tls-verify=false \
    "docker://${REGISTRY}/${src}" "docker://${REGISTRY}/${dst}"
  if [[ "$PRUNE_OLD" == "1" ]]; then
    echo "[prune] ${src}"
    skopeo delete --tls-verify=false "docker://${REGISTRY}/${src}"
  fi
}

infer_category() {
  local n; n="$(echo "$1" | tr '[:upper:]' '[:lower:]')"
  case "$n" in
    *rocm*|*cuda*|*nvidia*|*amd*|*intel*) echo hardware ;;
    *pytorch*|*torch*|*tensorflow*|*vllm*|*ollama*|*llama*|*jax*) echo framework ;;
    *python*|*conda*|*openjdk*|*java*|*node*|*golang*|*dotnet*) echo runtime ;;
    *) echo os ;;
  esac
}

repos=$(curl -fsS "${BASE}/v2/_catalog" | python3 -c 'import sys,json;print("\n".join(json.load(sys.stdin).get("repositories",[])))')
[[ -n "$repos" ]] || { echo "[info] registry 无仓库"; exit 0; }

while IFS= read -r repo; do
  [[ -z "$repo" ]] && continue
  tags=$(curl -fsS "${BASE}/v2/${repo}/tags/list" 2>/dev/null | python3 -c 'import sys,json;print("\n".join(json.load(sys.stdin).get("tags",[]) or []))' 2>/dev/null || true)
  [[ -z "$tags" ]] && continue

  if [[ "$repo" == "maas/base" ]]; then
    while IFS= read -r tag; do
      [[ "$tag" == *-latest ]] || continue
      flavor="${tag%-latest}"
      copy "maas/base:${tag}" "maas/flavor/${flavor}:latest"
    done <<< "$tags"
  elif [[ "$repo" == maas/base/* ]]; then
    name="${repo#maas/base/}"
    cat="$(infer_category "$name")"
    while IFS= read -r tag; do
      [[ -n "$tag" ]] && copy "${repo}:${tag}" "public/base/${cat}/${name}:${tag}"
    done <<< "$tags"
  elif [[ "$repo" == private/local/* ]]; then
    [[ -n "$TENANT" ]] || { echo "[warn] 跳过 ${repo}（未提供 --tenant）"; continue; }
    name="${repo#private/local/}"
    while IFS= read -r tag; do
      [[ -n "$tag" ]] && copy "${repo}:${tag}" "private/${TENANT}/${name}:${tag}"
    done <<< "$tags"
  fi
done <<< "$repos"

echo "[done] 迁移计划完成${DRY_RUN:+（dry-run）}"
