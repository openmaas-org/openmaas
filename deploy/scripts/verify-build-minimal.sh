#!/usr/bin/env bash
# =============================================================
# verify-build-minimal.sh —— Windows/WSL2 或低资源机器的分步构建验证
# 用法：
#   bash deploy/scripts/verify-build-minimal.sh
#   OPENMAAS_BUILD_RUNTIME=1 bash deploy/scripts/verify-build-minimal.sh
# 说明：
#   - 只构建基础镜像与 1–3 个核心 Java 服务，不启动完整平台
#   - 默认服务：maas-gateway admin-service model-service
#   - OPENMAAS_BUILD_RUNTIME=1 时额外构建 model-puller
# =============================================================
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
COMPOSE_DIR="$ROOT/deploy/docker-compose"
ENV_FILE="$COMPOSE_DIR/.env.quickstart"
SERVICES="${OPENMAAS_BUILD_SERVICES:-maas-gateway admin-service model-service}"
WITH_RUNTIME="${OPENMAAS_BUILD_RUNTIME:-0}"

command -v docker >/dev/null 2>&1 || { echo "[error] 需要 Docker"; exit 1; }
docker compose version >/dev/null 2>&1 || { echo "[error] 需要 Docker Compose v2"; exit 1; }

echo "[verify] 生成/校验 Quickstart 配置"
bash "$ROOT/deploy/scripts/quickstart.sh" --dry-run

VERSION="$(grep -E '^MAAS_RELEASE_TAG=' "$ENV_FILE" | head -1 | cut -d= -f2- || true)"
VERSION="${VERSION:-0.2.1}"

echo "[verify] 构建 Maven 依赖基础镜像"
bash "$ROOT/deploy/scripts/build-maven-deps.sh" --tag "$VERSION"

echo "[verify] 构建 CPU 运行时基础镜像"
bash "$ROOT/deploy/scripts/build-base.sh" --vendor cpu --tag "$VERSION"

cd "$COMPOSE_DIR"
read -ra services <<< "$SERVICES"
echo "[verify] 构建 Java 服务：${services[*]}"
docker compose --env-file "$ENV_FILE" \
  -f docker-compose.yml -f docker-compose.quickstart.yml \
  build "${services[@]}"

if [[ "$WITH_RUNTIME" == "1" ]]; then
  echo "[verify] 构建 Python 运行时：model-puller"
  docker compose --env-file "$ENV_FILE" \
    -f docker-compose.yml -f docker-compose.quickstart.yml \
    build model-puller
fi

echo "[verify] 检查 Java 镜像可启动"
for service in "${services[@]}"; do
  image="maas/${service}:${VERSION}"
  docker image inspect "$image" >/dev/null
  docker run --rm --entrypoint java "$image" -version
done

if [[ "$WITH_RUNTIME" == "1" ]]; then
  echo "[verify] 检查 Python 运行时依赖"
  docker run --rm --entrypoint python "maas/model-puller:${VERSION}" \
    -c "import model_puller; print('model_puller ok')"
fi

echo "[verify] 当前 Docker 磁盘占用"
docker system df
echo "[verify] 最小构建验证完成"
