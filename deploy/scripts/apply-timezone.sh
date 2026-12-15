#!/usr/bin/env bash
# =============================================================
# apply-timezone.sh —— 将时区应用到 maas 栈（写入 .env 并重建运行中的服务）
#
# 用法：
#   bash deploy/scripts/apply-timezone.sh [--tz Asia/Shanghai] [--yes]
#        [--env-file <file>] [--skip-compose]
#        [--agent-tag 0.4.1] [--registry <host:15000>] [--platform linux/amd64,linux/arm64] [--push]
#        [--skip-agent] [--verify-only]
#
# 行为：
#   1) 将 TZ/MAAS_TZ 写回 env 文件（默认 deploy/docker-compose/.env，
#      不存在时回退 .env.quickstart），并以新时区重建当前运行中的 maas compose 服务
#      （含 Java/runtime/apps；使用 --no-deps 不动未运行的可选服务）；
#   2) 可选：以新 tag 重建并推送 node-agent 多架构镜像（含 tzdata），并提示重装/自更新；
#   3) 输出 maas 容器时区验证汇总（TZ env + 容器内 date）。
#
# 说明：
#   - node-agent 编排的组件容器需在管理面「卸载→重新部署」以注入新 TZ/MAAS_TZ；
#   - 海外独立算力节点：重跑接入命令，或在安装时显式传 TZ/MAAS_TZ；
#   - 已有环境改时区会影响配额/计量/统计的“日/月”边界，请评估历史数据后再切换。
# =============================================================
set -euo pipefail
cd "$(dirname "$0")/../.."

TZ_NAME="${MAAS_TZ:-${TZ:-Asia/Shanghai}}"
ASSUME_YES=false
AGENT_TAG=""
REGISTRY="${MAAS_REGISTRY_HOST:-}"
PLATFORM="${MAAS_PLATFORMS:-linux/amd64,linux/arm64}"
PUSH=false
SKIP_COMPOSE=false
SKIP_AGENT=false
VERIFY_ONLY=false
ENV_FILE=""

while [[ $# -gt 0 ]]; do
  case "$1" in
    --tz) TZ_NAME="$2"; shift 2;;
    --yes) ASSUME_YES=true; shift;;
    --env-file) ENV_FILE="$2"; shift 2;;
    --agent-tag) AGENT_TAG="$2"; shift 2;;
    --registry) REGISTRY="$2"; shift 2;;
    --platform) PLATFORM="$2"; shift 2;;
    --push) PUSH=true; shift;;
    --skip-compose) SKIP_COMPOSE=true; shift;;
    --skip-agent) SKIP_AGENT=true; shift;;
    --verify-only) VERIFY_ONLY=true; shift;;
    -h|--help) sed -n '2,25p' "$0"; exit 0;;
    *) echo "unknown arg: $1"; exit 1;;
  esac
done

COMPOSE_DIR="deploy/docker-compose"
COMPOSE_FILE="$COMPOSE_DIR/docker-compose.yml"

# 选择 env 文件：显式指定 > .env > .env.quickstart
if [[ -z "$ENV_FILE" ]]; then
  if [[ -f "$COMPOSE_DIR/.env" ]]; then
    ENV_FILE="$COMPOSE_DIR/.env"
  elif [[ -f "$COMPOSE_DIR/.env.quickstart" ]]; then
    ENV_FILE="$COMPOSE_DIR/.env.quickstart"
  fi
fi

verify() {
  echo ""
  echo "================ maas 容器时区验证（期望 $TZ_NAME） ================"
  printf "%-24s %-16s %s\n" "CONTAINER" "TZ(env)" "容器内日期"
  local names
  names=$(docker ps --format '{{.Names}}' | grep -E '^maas-' || true)
  local c tz_env d
  for c in $names; do
    tz_env=$(docker inspect -f '{{range .Config.Env}}{{println .}}{{end}}' "$c" 2>/dev/null | sed -n 's/^TZ=//p' | head -1)
    d=$(docker exec "$c" date '+%Y-%m-%d %H:%M:%S %Z%z' 2>/dev/null || echo '-')
    printf "%-24s %-16s %s\n" "$c" "${tz_env:-（无）}" "$d"
  done
  echo "==================================================================="
}

if $VERIFY_ONLY; then
  verify
  exit 0
fi

# 0) 写回 env 文件（TZ/MAAS_TZ）
set_env_value() {
  local key="$1" value="$2" file="$3"
  if grep -qE "^${key}=" "$file"; then
    sed -i -E "s#^${key}=.*#${key}=${value}#" "$file"
  else
    printf '%s=%s\n' "$key" "$value" >> "$file"
  fi
}

if [[ -n "$ENV_FILE" && -w "$ENV_FILE" ]]; then
  set_env_value TZ "$TZ_NAME" "$ENV_FILE"
  set_env_value MAAS_TZ "$TZ_NAME" "$ENV_FILE"
  echo "[0/3] 已写入时区到 $ENV_FILE（TZ=$TZ_NAME, MAAS_TZ=$TZ_NAME）"
elif [[ -n "$ENV_FILE" ]]; then
  echo "[0/3] 警告：$ENV_FILE 不可写，跳过写入时区（仅本次重建生效）"
else
  echo "[0/3] 警告：未找到 .env/.env.quickstart，跳过写入；可用 --env-file 指定"
fi

# 1) 以新时区重建当前运行中的 maas compose 服务
if ! $SKIP_COMPOSE; then
  if ! $ASSUME_YES; then
    read -rp "将重建当前运行中的 maas 服务以应用时区 $TZ_NAME，可能有短暂中断。继续？[y/N]: " ans
    [[ "${ans,,}" == "y" ]] || { echo "已取消"; exit 1; }
  fi
  COMPOSE_ARGS=(-f "$COMPOSE_FILE")
  if [[ -n "$ENV_FILE" ]]; then
    COMPOSE_ARGS+=(--env-file "$ENV_FILE")
  fi
  if [[ "$ENV_FILE" == *.env.quickstart ]]; then
    COMPOSE_ARGS+=(-f "$COMPOSE_DIR/docker-compose.quickstart.yml")
  fi

  mapfile -t configured < <(docker compose "${COMPOSE_ARGS[@]}" config --services 2>/dev/null | sort -u || true)
  declare -A is_configured=()
  for s in "${configured[@]}"; do is_configured["$s"]=1; done

  running_services=()
  while IFS=$'\t' read -r name svc; do
    [[ "$name" == maas-* ]] || continue
    [[ -n "$svc" ]] || continue
    if [[ -n "${is_configured[$svc]:-}" ]]; then
      running_services+=("$svc")
    fi
  done < <(docker ps --format '{{.Names}}\t{{.Label "com.docker.compose.service"}}')

  # 去重
  if [[ ${#running_services[@]} -gt 0 ]]; then
    mapfile -t running_services < <(printf '%s\n' "${running_services[@]}" | sort -u)
    echo "[1/3] 重建运行中的 maas 服务（TZ=$TZ_NAME，共 ${#running_services[@]} 个）"
    TZ="$TZ_NAME" MAAS_TZ="$TZ_NAME" docker compose "${COMPOSE_ARGS[@]}" \
      up -d --force-recreate --no-deps "${running_services[@]}"
  else
    echo "[1/3] 未发现运行中的 maas compose 服务；尝试启动核心基础设施与前端"
    TZ="$TZ_NAME" MAAS_TZ="$TZ_NAME" docker compose "${COMPOSE_ARGS[@]}" \
      up -d --no-deps nacos redis postgres minio maas-web
  fi
else
  echo "[1/3] 跳过服务重建（--skip-compose）"
fi

# 2) 可选：重建并推送 node-agent 多架构镜像（含 tzdata）
if ! $SKIP_AGENT && [[ -n "$AGENT_TAG" ]]; then
  echo "[2/3] 重建 node-agent 镜像 tag=$AGENT_TAG（含 tzdata）"
  local_args=(--role node-agent --tag "$AGENT_TAG" --platform "$PLATFORM")
  if [[ -n "$REGISTRY" ]]; then
    local_args+=(--registry "$REGISTRY")
    if $PUSH || [[ "$PLATFORM" == *","* ]]; then local_args+=(--push); fi
  fi
  MAAS_TZ="$TZ_NAME" bash deploy/scripts/build-components.sh "${local_args[@]}"
  echo ""
  echo "  下一步："
  echo "    - 管理面设置 MAAS_AGENT_IMAGE=${REGISTRY:+$REGISTRY/}maas/node-agent:${AGENT_TAG} 并重启 node-service"
  echo "    - 节点重跑一键接入，或管理面「更新代理」自更新到该 tag"
else
  echo "[2/3] 跳过 node-agent 镜像重建（未指定 --agent-tag 或 --skip-agent）"
fi

# 3) 验证
echo "[3/3] 验证"
verify
echo ""
echo "提示："
echo "  - node-agent 编排的组件容器需在管理面「卸载→重新部署」以注入新 TZ/MAAS_TZ；"
echo "  - 独立算力节点请重跑接入命令（会自动携带管理面时区），或在安装时显式传 TZ/MAAS_TZ；"
echo "  - 已有环境切换时区会影响配额/计量/统计日界，请先评估历史数据。"
