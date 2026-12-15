#!/usr/bin/env bash
# 同步 trivy 漏洞库到内网 registry（作为工具镜像 public/base/tool/trivy-db、trivy-java-db）。
# 用法：REGISTRY=registry.example.com:15000 bash deploy/scripts/sync-trivy-db.sh
set -euo pipefail
REGISTRY="${REGISTRY:-${1:-}}"
[[ -z "$REGISTRY" ]] && { echo "usage: REGISTRY=<host:port> $0"; exit 1; }
sync_one() {
  local src="$1" dst="$2"
  echo "[sync] $src -> $REGISTRY/$dst"
  docker pull "$src"
  docker tag "$src" "$REGISTRY/$dst"
  docker push "$REGISTRY/$dst"
}
sync_one aquasec/trivy-db:2      public/base/tool/trivy-db:2
sync_one aquasec/trivy-java-db:1 public/base/tool/trivy-java-db:1
echo "[sync] done. 之后可在「基础镜像」列表对 trivy-db/trivy-java-db 执行“重新拉取”以刷新 digest。"
