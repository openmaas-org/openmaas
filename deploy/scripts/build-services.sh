#!/usr/bin/env bash
# 构建 Java 管理面服务镜像；默认先 bump 小版本，再统一使用 MAAS_SERVICE_TAG 构建。
# 用法：bash deploy/scripts/build-services.sh [--tag X.Y.Z] [--no-bump] [service...]
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
cd "$ROOT/deploy/docker-compose"
TAG=""
BUMP=true
SERVICES=()
while [[ $# -gt 0 ]]; do
  case "$1" in
    --tag) TAG="$2"; shift 2;;
    --no-bump) BUMP=false; shift;;
    -*) echo "unknown arg: $1"; exit 1;;
    *) SERVICES+=("$1"); shift;;
  esac
done
if [[ -z "$TAG" ]]; then
  if $BUMP; then
    TAG="$(bash "$ROOT/deploy/scripts/bump-service-tag.sh")"
  else
    TAG="$(grep -E '^MAAS_SERVICE_TAG=' "$ROOT/deploy/docker-compose/.env" 2>/dev/null | head -1 | cut -d= -f2- || true)"
    TAG="${TAG:-0.1.0}"
  fi
fi
if [[ ${#SERVICES[@]} -eq 0 ]]; then
  SERVICES=(maas-gateway model-service dataset-service training-service image-service artifact-service file-service serving-service eval-service compress-service scheduler-service assistant-service admin-service node-service chat-service speech-service)
fi
export MAAS_SERVICE_TAG="$TAG"
echo "[build-services] tag=$TAG services=${SERVICES[*]}"
docker compose build "${SERVICES[@]}"
cat <<TIP
[build-services] 完成。未自动重建运行容器。
部署：cd deploy/docker-compose && docker compose up -d --no-deps ${SERVICES[*]}
TIP
