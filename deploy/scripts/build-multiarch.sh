#!/usr/bin/env bash
# =============================================================
# build-multiarch.sh —— 多架构一键构建（基础镜像 + 全部节点组件）
# 用法：
#   REGISTRY=registry.example.com:15000 bash deploy/scripts/build-multiarch.sh \
#     [--platform linux/amd64,linux/arm64] [--tag 0.1.0] [--vendor cpu] [--push]
# 说明：
#   - 默认平台集 MAAS_PLATFORMS（linux/amd64,linux/arm64）
#   - 先校验/安装 binfmt（跨架构构建），再构建 maas/flavor/<vendor> 与全部组件并推送 registry
#   - GPU 引擎（CUDA/ROCm）上游多为 amd64，本脚本聚焦自研组件与 CPU 基础镜像
# =============================================================
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
PLATFORM="${MAAS_PLATFORMS:-linux/amd64,linux/arm64}"
TAG="${MAAS_TAG:-0.1.0}"
VENDOR="${MAAS_BASE_VENDOR:-cpu}"
REGISTRY="${REGISTRY:-${MAAS_REGISTRY_HOST:-}}"
ROLES="${ROLES:-all}"

while [[ $# -gt 0 ]]; do
  case "$1" in
    --platform) PLATFORM="$2"; shift 2;;
    --tag) TAG="$2"; shift 2;;
    --vendor) VENDOR="$2"; shift 2;;
    --registry) REGISTRY="$2"; shift 2;;
    --roles) ROLES="$2"; shift 2;;
    *) echo "unknown arg: $1"; exit 1;;
  esac
done

[[ -n "$REGISTRY" ]] || { echo "[error] 多架构构建需 registry：设置 REGISTRY 或 --registry"; exit 1; }
echo "[multiarch] platforms=$PLATFORM registry=$REGISTRY vendor=$VENDOR tag=$TAG roles=$ROLES"

# binfmt（跨架构模拟）校验
if ! ls /proc/sys/fs/binfmt_misc/qemu-* >/dev/null 2>&1; then
  echo "[multiarch] 安装 binfmt（qemu）：docker run --privileged --rm tonistiigi/binfmt --install all"
  docker run --privileged --rm tonistiigi/binfmt --install all || true
fi

# 1) 基础镜像（多架构）
echo "[multiarch] 构建基础镜像 maas/flavor:$VENDOR"
bash "$ROOT/deploy/scripts/build-base.sh" --vendor "$VENDOR" --platform "$PLATFORM" \
  --registry "$REGISTRY" --push --tag "$TAG" 2>/dev/null \
  || bash "$ROOT/deploy/scripts/build-base.sh" --vendor "$VENDOR" --platform "$PLATFORM" --push

# 2) 全部节点组件（多架构，推送）
echo "[multiarch] 构建组件：$ROLES"
bash "$ROOT/deploy/scripts/build-components.sh" --role "$ROLES" --tag "$TAG" \
  --platform "$PLATFORM" --registry "$REGISTRY" --push

echo "[multiarch] 完成。验证：docker buildx imagetools inspect ${REGISTRY}/maas/node-agent:${TAG}"
