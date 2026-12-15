#!/usr/bin/env bash
# =============================================================
# warm-build-cache.sh —— 预热构建缓存（Java ~/.m2 与 Python pip/apt）
#
# 用法：
#   bash deploy/scripts/warm-build-cache.sh [--skip-java] [--skip-python]
#
# 说明：
#   - Java：仅构建各服务镜像的 build 阶段（--target build），把依赖灌入 ~/.m2 缓存；
#   - Python：本地单架构构建全部运行时组件（--single），灌入 pip/apt 缓存。
#   预热后，日常增量构建将显著加快（Java 秒级、Python 十秒级）。
# =============================================================
set -euo pipefail
cd "$(dirname "$0")/../.."

DO_JAVA=true
DO_PY=true
while [[ $# -gt 0 ]]; do
  case "$1" in
    --skip-java) DO_JAVA=false; shift;;
    --skip-python) DO_PY=false; shift;;
    -h|--help) sed -n '2,12p' "$0"; exit 0;;
    *) echo "unknown arg: $1"; exit 1;;
  esac
done

echo "[warm] 预拉基础镜像"
for img in maven:3.9-eclipse-temurin-17 eclipse-temurin:17-jre python:3.12-slim; do
  docker pull "$img" >/dev/null 2>&1 || echo "[warn] 拉取失败（可忽略）: $img"
done

if $DO_JAVA; then
  echo "[warm] 构建 Maven 依赖基础镜像 maas/maven-deps（第一阶段）"
  bash deploy/scripts/build-maven-deps.sh --tag 0.1.0 || echo "[warn] maven-deps 构建失败（可忽略）"
  echo "[warm] 预热 Java 应用镜像构建"
  for df in maas-services/*/Dockerfile maas-gateway/Dockerfile; do
    svc="$(basename "$(dirname "$df")")"
    echo "  - $svc"
    docker build --target build -f "$df" -t "maas/warm:${svc}" . >/dev/null 2>&1 \
      || echo "[warn] 预热失败（可忽略）: $svc"
  done
fi

if $DO_PY; then
  echo "[warm] 构建运行时基础镜像 maas/base（第一阶段）"
  bash deploy/scripts/build-base.sh --vendor cpu || echo "[warn] 基础镜像构建失败（可忽略）"
  echo "[warm] 预热 Python 依赖（pip 缓存，基于基础镜像）"
  bash deploy/scripts/build-components.sh --role all --single || echo "[warn] Python 预热部分失败（可忽略）"
fi

echo "[warm] 完成。后续构建将命中缓存。"
