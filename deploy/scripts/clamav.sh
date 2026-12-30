#!/usr/bin/env bash
# =============================================================
# clamav.sh —— ClamAV 可选能力管理（构建/启用/停用/状态）
# 用法：
#   bash deploy/scripts/clamav.sh build [--platform ...] [--registry ...] [--push]
#   bash deploy/scripts/clamav.sh enable [--build] [--skip-freshclam]
#   bash deploy/scripts/clamav.sh disable
#   bash deploy/scripts/clamav.sh status
# 说明：
#   - 默认不启用 ClamAV；enable 才启动 security-clamd 并切换 model-scanner
#   - 默认使用 deploy/docker-compose/.env.quickstart；可用 --env-file 指定
#   - 仅重启 security-clamd 与 model-scanner，不重建其他服务
# =============================================================
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
COMPOSE_DIR="$ROOT/deploy/docker-compose"
ENV_FILE="$COMPOSE_DIR/.env.quickstart"
ACTION="${1:-}"
[[ -n "$ACTION" ]] && shift || true
BUILD=false
SKIP_FRESHCALM=false
BUILD_ARGS=()

while [[ $# -gt 0 ]]; do
  case "$1" in
    --env-file) ENV_FILE="$2"; shift 2;;
    --build) BUILD=true; shift;;
    --skip-freshclam) SKIP_FRESHCALM=true; shift;;
    --platform) BUILD_ARGS+=(--platform "$2"); shift 2;;
    --registry) BUILD_ARGS+=(--registry "$2"); shift 2;;
    --push) BUILD_ARGS+=(--push); shift;;
    --tag) BUILD_ARGS+=(--tag "$2"); shift 2;;
    -h|--help) sed -n '2,15p' "$0"; exit 0;;
    *) echo "[error] unknown arg: $1" >&2; exit 2;;
  esac
done

case "$ACTION" in
  build|enable|disable|status) ;;
  *) echo "[error] 用法：$0 build|enable|disable|status [--build]" >&2; exit 2;;
esac

if [[ "$ACTION" == "build" ]]; then
  bash "$ROOT/deploy/scripts/build-clamav.sh" "${BUILD_ARGS[@]}"
  exit 0
fi

[[ -f "$ENV_FILE" ]] || { echo "[error] env 文件不存在：$ENV_FILE（请先运行 quickstart 或指定 --env-file）" >&2; exit 1; }
cd "$COMPOSE_DIR"
COMPOSE_FILES=(-f docker-compose.yml)
if [[ "$(basename "$ENV_FILE")" == ".env.quickstart" ]]; then
  COMPOSE_FILES+=(-f docker-compose.quickstart.yml)
fi

get_env() { grep -E "^$1=" "$ENV_FILE" | head -1 | cut -d= -f2- || true; }
VERSION="${MAAS_RELEASE_TAG:-$(get_env MAAS_RELEASE_TAG)}"
VERSION="${VERSION:-0.2.1}"
CLAMAV_IMAGE="${MAAS_CLAMAV_IMAGE:-$(get_env MAAS_CLAMAV_IMAGE)}"
CLAMAV_IMAGE="${CLAMAV_IMAGE:-maas/security-clamd:${VERSION}}"

compose_enabled() {
  CLAMAV_ENABLED=true CLAMAV_MODE=clamd docker compose \
    --env-file "$ENV_FILE" "${COMPOSE_FILES[@]}" \
    -f docker-compose.clamav.yml --profile clamav "$@"
}

compose_base() {
  CLAMAV_ENABLED=false CLAMAV_MODE=none docker compose \
    --env-file "$ENV_FILE" "${COMPOSE_FILES[@]}" "$@"
}

wait_clamd() {
  for _ in $(seq 1 60); do
    status="$(docker inspect -f '{{if .State.Health}}{{.State.Health.Status}}{{else}}{{.State.Status}}{{end}}' maas-security-clamd 2>/dev/null || true)"
    if [[ "$status" == "healthy" ]]; then
      return 0
    fi
    sleep 2
  done
  echo "[error] security-clamd 未在预期时间内健康" >&2
  docker logs --tail 40 maas-security-clamd 2>&1 || true
  return 1
}

case "$ACTION" in
  enable)
    if $BUILD; then
      build_cmd=(bash "$ROOT/deploy/scripts/build-clamav.sh" --image "$CLAMAV_IMAGE" "${BUILD_ARGS[@]}")
      if $SKIP_FRESHCALM; then
        build_cmd+=(--skip-freshclam)
      fi
      "${build_cmd[@]}"
    fi
    if ! docker image inspect "$CLAMAV_IMAGE" >/dev/null 2>&1; then
      echo "[error] 缺少 ClamAV 镜像：$CLAMAV_IMAGE" >&2
      echo "        先执行：bash deploy/scripts/build-clamav.sh --tag ${CLAMAV_IMAGE##*:}" >&2
      exit 1
    fi
    echo "[clamav] 启用 ClamAV（镜像：$CLAMAV_IMAGE）"
    compose_enabled up -d security-clamd model-scanner
    wait_clamd
    echo "[clamav] 已启用；model-scanner 将使用 clamd 沙箱"
    ;;
  disable)
    echo "[clamav] 停用 ClamAV"
    compose_base up -d --no-deps model-scanner
    compose_base --profile clamav rm -sf security-clamd >/dev/null 2>&1 || true
    echo "[clamav] 已停用；模型扫描仍执行内置安全检查"
    ;;
  status)
    docker ps -a --filter 'name=maas-security-clamd' --filter 'name=maas-model-scanner' --format '{{.Names}}	{{.Status}}' || true
    docker image inspect "$CLAMAV_IMAGE" --format '{{.Repository}}:{{.Tag}} {{.Id}}' 2>/dev/null || echo "[clamav] 镜像未构建：$CLAMAV_IMAGE"
    ;;
esac
