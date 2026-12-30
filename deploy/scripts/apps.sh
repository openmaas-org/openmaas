#!/usr/bin/env bash
# =============================================================
# apps.sh —— App Plane 启停入口（Compose 骨架）
#
# 用法：
#   bash deploy/scripts/apps.sh list
#   bash deploy/scripts/apps.sh status speech
#   bash deploy/scripts/apps.sh enable speech
#   bash deploy/scripts/apps.sh disable speech
#   bash deploy/scripts/apps.sh purge speech
#
# 说明：
#   - 默认只启动 Core；enable 才启动对应 Compose profile。
#   - disable 停止服务并保留数据；purge 仅提示，Phase 1 不自动删数据。
#   - COMPOSE_FILE 可覆盖（默认单机根级 compose）。
# =============================================================
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
REGISTRY="$ROOT/deploy/apps/apps.yaml"
COMPOSE_FILE="${COMPOSE_FILE:-$ROOT/deploy/docker-compose/docker-compose.yml}"
COMPOSE_FILES=(-f "$COMPOSE_FILE")

# GPU 节点自动叠加 overlay，确保 App Plane 的 translation-llm-worker 获得设备与租约配置。
if [ -e /dev/kfd ] && [ -e /dev/dri ] && command -v rocm-smi >/dev/null 2>&1; then
  GPU_OVERLAY="$ROOT/deploy/docker-compose/docker-compose.gpu.yml"
  case " ${COMPOSE_FILES[*]} " in
    *" docker-compose.gpu.yml "*) ;;
    *) COMPOSE_FILES+=(-f "$GPU_OVERLAY"); echo "[apps] GPU 节点：已叠加 docker-compose.gpu.yml" ;;
  esac
fi

compose() {
  docker compose "${COMPOSE_FILES[@]}" "$@"
}

usage() {
  sed -n '2,20p' "$0"
}

require_app() {
  local app="$1"
  if ! python3 - "$REGISTRY" "$app" <<'PY'
import sys, yaml, pathlib
data = yaml.safe_load(pathlib.Path(sys.argv[1]).read_text(encoding="utf-8")) or {}
sys.exit(0 if sys.argv[2] in (data.get("apps") or {}) else 1)
PY
  then
    echo "[apps] 未知应用: $app" >&2
    exit 1
  fi
}

field() {
  local app="$1" field="$2"
  python3 - "$REGISTRY" "$app" "$field" <<'PY'
import sys, yaml, pathlib
data = yaml.safe_load(pathlib.Path(sys.argv[1]).read_text(encoding="utf-8")) or {}
value = (data.get("apps") or {}).get(sys.argv[2], {}).get(sys.argv[3])
if isinstance(value, list):
    print("\n".join(str(v) for v in value))
elif value is not None:
    print(value)
PY
}

cmd="${1:-help}"
case "$cmd" in
  list)
    python3 - "$REGISTRY" <<'PY'
import sys, yaml, pathlib
data = yaml.safe_load(pathlib.Path(sys.argv[1]).read_text(encoding="utf-8")) or {}
for app_id, app in (data.get("apps") or {}).items():
    print(f"{app_id}\tprofile={app.get('composeProfile')}\tdefault={app.get('enabledByDefault')}\t"
          f"services={','.join(app.get('services') or [])}")
PY
    ;;
  status)
    app="${2:-}"; require_app "$app"
    services="$(field "$app" services | tr '\n' ' ')"
    compose ps $services
    ;;
  enable)
    app="${2:-}"; require_app "$app"
    profile="$(field "$app" composeProfile)"
    services="$(field "$app" services | tr '\n' ' ')"
    echo "[apps] enabling $app (profile=$profile)"
    compose --profile "$profile" up -d $services
    target_file="$ROOT/deploy/monitoring/targets/apps/$app.json"
    if [ -f "$target_file.example" ]; then cp "$target_file.example" "$target_file"; fi
    ;;
  disable)
    app="${2:-}"; require_app "$app"
    profile="$(field "$app" composeProfile)"
    services="$(field "$app" services | tr '\n' ' ')"
    echo "[apps] disabling $app (保留数据)"
    compose --profile "$profile" stop $services
    rm -f "$ROOT/deploy/monitoring/targets/apps/$app.json"
    ;;
  purge)
    app="${2:-}"; require_app "$app"
    echo "[apps] purge 未自动执行：需要显式清理数据库表与对象存储（Silo）应用前缀。"
    echo "[apps] 请先备份，再按 runbook 执行；不会删除 Core 数据。"
    exit 2
    ;;
  help|-h|--help)
    usage
    ;;
  *)
    echo "[apps] 未知命令: $cmd" >&2
    usage >&2
    exit 1
    ;;
esac
