#!/usr/bin/env bash
# =============================================================
# build-maven-deps.sh —— 构建 Maven 依赖基础镜像 maas/maven-deps（两阶段之第一阶段）
# 用法：
#   bash build-maven-deps.sh [--tag 0.1.0] [--platform linux/amd64,linux/arm64]
#        [--registry <addr>] [--push] [--mirror <url>]
# 说明：预热全部 Maven 依赖/插件到镜像内 ~/.m2；Java 应用镜像基于它，构建时基本无需联网。
# =============================================================
set -euo pipefail
cd "$(dirname "$0")/../.."

TAG="0.1.0"; PLATFORM=""; REGISTRY=""; PUSH=false
MIRROR="${MAVEN_MIRROR_URL:-https://maven.aliyun.com/repository/public}"
while [[ $# -gt 0 ]]; do
  case "$1" in
    --tag) TAG="$2"; shift 2;;
    --platform) PLATFORM="$2"; shift 2;;
    --registry) REGISTRY="$2"; shift 2;;
    --push) PUSH=true; shift;;
    --mirror) MIRROR="$2"; shift 2;;
    *) echo "unknown arg: $1"; exit 1;;
  esac
done

NAME="maas/maven-deps:${TAG}"
ALIAS="maas/maven-deps:latest"
[[ -n "$REGISTRY" ]] && { NAME="${REGISTRY}/maas/maven-deps:${TAG}"; ALIAS="${REGISTRY}/maas/maven-deps:latest"; }

echo "[build-maven-deps] tag=$TAG platform=${PLATFORM:-local} mirror=$MIRROR"
if [[ -n "$PLATFORM" ]]; then
  docker buildx build --platform "$PLATFORM" \
    -f deploy/scripts/Dockerfile.maven-deps \
    --build-arg MAVEN_MIRROR_URL="$MIRROR" \
    -t "$NAME" -t "$ALIAS" --push .
else
  docker build -f deploy/scripts/Dockerfile.maven-deps \
    --build-arg MAVEN_MIRROR_URL="$MIRROR" \
    -t "$NAME" -t "$ALIAS" .
fi
echo "[build-maven-deps] done: $NAME"
