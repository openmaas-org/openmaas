#!/usr/bin/env bash
# =============================================================
# ensure-helm.sh —— 获取可用的 Helm CLI（永久本地缓存，不依赖预装）
# 用法：
#   HELM="$(bash deploy/scripts/ensure-helm.sh)"
# 优先级：
#   1) HELM_BIN 显式路径
#   2) 系统 PATH 中的 helm
#   3) ~/.cache/openmaas/helm/<version>/<arch>/helm（首次自动下载并校验 sha256）
# 环境变量：
#   HELM_VERSION=3.16.4
#   HELM_INSTALL_BASE_URL=https://get.helm.sh
#   HELM_CACHE_DIR=~/.cache/openmaas/helm
# =============================================================
set -euo pipefail

VERSION="${HELM_VERSION:-3.16.4}"
BASE_URL="${HELM_INSTALL_BASE_URL:-https://get.helm.sh}"
CACHE_ROOT="${HELM_CACHE_DIR:-${XDG_CACHE_HOME:-$HOME/.cache}/openmaas/helm}"

if [[ -n "${HELM_BIN:-}" && -x "${HELM_BIN}" ]]; then
  printf '%s\n' "${HELM_BIN}"
  exit 0
fi
if command -v helm >/dev/null 2>&1; then
  command -v helm
  exit 0
fi

case "$(uname -m)" in
  x86_64|amd64) ARCH="amd64" ;;
  aarch64|arm64) ARCH="arm64" ;;
  *) echo "[ensure-helm] 不支持的架构: $(uname -m)" >&2; exit 1 ;;
esac

CACHE_DIR="${CACHE_ROOT}/${VERSION}/${ARCH}"
HELM_BIN_PATH="${CACHE_DIR}/helm"
if [[ -x "${HELM_BIN_PATH}" ]]; then
  printf '%s\n' "${HELM_BIN_PATH}"
  exit 0
fi

mkdir -p "${CACHE_DIR}"
TMP_DIR="$(mktemp -d)"
trap 'rm -rf "${TMP_DIR}"' EXIT
ARCHIVE="${TMP_DIR}/helm.tar.gz"
CHECKSUM="${TMP_DIR}/helm.tar.gz.sha256sum"
URL="${BASE_URL}/helm-v${VERSION}-linux-${ARCH}.tar.gz"

echo "[ensure-helm] 下载 Helm ${VERSION} (${ARCH}) -> ${CACHE_DIR}" >&2
if command -v curl >/dev/null 2>&1; then
  curl -fsSL --retry 3 --connect-timeout 15 "${URL}" -o "${ARCHIVE}"
  curl -fsSL --retry 3 --connect-timeout 15 "${URL}.sha256sum" -o "${CHECKSUM}" || true
elif command -v wget >/dev/null 2>&1; then
  wget -q --tries=3 --timeout=15 -O "${ARCHIVE}" "${URL}"
  wget -q --tries=3 --timeout=15 -O "${CHECKSUM}" "${URL}.sha256sum" || true
else
  echo "[ensure-helm] 需要 curl 或 wget 下载 Helm" >&2
  exit 1
fi

if [[ -s "${CHECKSUM}" ]]; then
  EXPECTED="$(awk '{print $1; exit}' "${CHECKSUM}")"
  ACTUAL="$(sha256sum "${ARCHIVE}" | awk '{print $1}')"
  if [[ "${EXPECTED}" != "${ACTUAL}" ]]; then
    echo "[ensure-helm] sha256 校验失败" >&2
    exit 1
  fi
fi

tar -xzf "${ARCHIVE}" -C "${TMP_DIR}"
EXTRACTED="$(find "${TMP_DIR}" -type f -name helm | head -1)"
if [[ -z "${EXTRACTED}" ]]; then
  echo "[ensure-helm] 解压后未找到 helm" >&2
  exit 1
fi
install -m 0755 "${EXTRACTED}" "${HELM_BIN_PATH}"
printf '%s\n' "${HELM_BIN_PATH}"
