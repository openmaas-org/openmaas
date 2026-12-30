#!/usr/bin/env bash
# =============================================================
# verify-pull-batches.sh —— 基模 / 数据集 / 镜像分批验证
# 用法：
#   bash deploy/scripts/verify-pull-batches.sh model
#   bash deploy/scripts/verify-pull-batches.sh dataset
#   bash deploy/scripts/verify-pull-batches.sh image
#   bash deploy/scripts/verify-pull-batches.sh status
#   bash deploy/scripts/verify-pull-batches.sh down
# 选项：
#   --no-build     跳过 Java/运行时构建
#   --with-scan    dataset 启用 scanner/indexer/transformer；
#                  image 启用 image-scanner
# 说明：
#   - 每次只保留公共基础服务 + 当前批次服务
#   - 不启动训练/推理/图像/语音/翻译 worker
#   - 不自动拉取业务数据；脚本只准备环境
# =============================================================
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
COMPOSE_DIR="$ROOT/deploy/docker-compose"
ENV_FILE="$COMPOSE_DIR/.env.quickstart"
MODE="${1:-}"
[[ -n "$MODE" ]] && shift || true

NO_BUILD=false
WITH_SCAN=false
while [[ $# -gt 0 ]]; do
  case "$1" in
    --no-build) NO_BUILD=true; shift;;
    --with-scan) WITH_SCAN=true; shift;;
    *) echo "[error] unknown arg: $1"; exit 1;;
  esac
done

case "$MODE" in
  model|dataset|image|status|down) ;;
  *) echo "[error] 用法：$0 model|dataset|image|status|down [--no-build] [--with-scan]"; exit 1;;
esac

command -v docker >/dev/null 2>&1 || { echo "[error] 需要 Docker"; exit 1; }
docker compose version >/dev/null 2>&1 || { echo "[error] 需要 Docker Compose v2"; exit 1; }
command -v curl >/dev/null 2>&1 || { echo "[error] 需要 curl"; exit 1; }

if [[ ! -f "$ENV_FILE" ]]; then
  bash "$ROOT/deploy/scripts/quickstart.sh" --dry-run
else
  bash "$ROOT/deploy/scripts/quickstart.sh" --dry-run >/dev/null
fi

cd "$COMPOSE_DIR"
dc() {
  docker compose --env-file "$ENV_FILE" \
    -f docker-compose.yml -f docker-compose.quickstart.yml "$@"
}

INFRA=(postgres redis minio nacos)
COMMON=(admin-service maas-gateway maas-web)
BATCH_SERVICES=(
  model-service model-puller model-scanner security-clamd
  dataset-service dataset-importer dataset-scanner dataset-indexer dataset-transformer
  artifact-service training-service compress-service
  image-service image-scanner zot
  model-trainer model-compressor model-inference-worker model-ollama-worker ollama
)

if [[ "$MODE" == "status" ]]; then
  dc ps
  echo
  docker stats --no-stream
  exit 0
fi

if [[ "$MODE" == "down" ]]; then
  echo "[batch] 停止批次服务（保留基础设施）"
  dc stop "${BATCH_SERVICES[@]}" || true
  echo "[batch] 已停止"
  exit 0
fi

MINIO_IMAGE="$(grep -E '^MINIO_IMAGE=' "$ENV_FILE" | head -1 | cut -d= -f2- || true)"
MINIO_IMAGE="${MINIO_IMAGE:-pgsty/silo:RELEASE.2026-12-16T00-00-00Z}"
if ! docker image inspect "$MINIO_IMAGE" >/dev/null 2>&1; then
  echo "[batch] 拉取对象存储镜像（Silo）：$MINIO_IMAGE"
  if ! docker pull "$MINIO_IMAGE"; then
    echo "[error] 对象存储镜像（Silo）不可拉取：$MINIO_IMAGE"
    exit 1
  fi
fi

BUILD_SERVICES=(admin-service maas-gateway)
START_SERVICES=()
case "$MODE" in
  model)
    BUILD_SERVICES+=(model-service model-puller)
    START_SERVICES=(model-service model-puller)
    ;;
  dataset)
    BUILD_SERVICES+=(dataset-service dataset-importer)
    START_SERVICES=(dataset-service dataset-importer)
    if $WITH_SCAN; then
      BUILD_SERVICES+=(dataset-scanner dataset-indexer dataset-transformer)
      START_SERVICES+=(dataset-scanner dataset-indexer dataset-transformer)
    fi
    ;;
  image)
    BUILD_SERVICES+=(image-service)
    START_SERVICES=(image-service)
    if $WITH_SCAN; then
      BUILD_SERVICES+=(image-scanner)
      START_SERVICES+=(image-scanner)
    fi
    ;;
esac

if ! $NO_BUILD; then
  echo "[batch] 构建：${BUILD_SERVICES[*]}"
  dc build "${BUILD_SERVICES[@]}"
fi

echo "[batch] 停止其他批次服务"
dc stop "${BATCH_SERVICES[@]}" || true

echo "[batch] 启动基础设施与公共管理面"
dc up -d "${INFRA[@]}"
dc up -d --no-deps admin-service
dc up -d --no-deps maas-gateway
dc up -d --no-deps maas-web

if [[ "$MODE" == "image" ]]; then
  echo "[batch] 启动本地 registry"
  dc --profile registry up -d zot
fi

echo "[batch] 启动当前批次：${START_SERVICES[*]}"
if $WITH_SCAN && [[ "$MODE" == "image" ]]; then
  dc up -d --no-deps image-service
  dc --profile scanner up -d --no-deps image-scanner
else
  dc up -d --no-deps "${START_SERVICES[@]}"
fi

echo "[batch] 等待网关健康"
gateway_ok=false
for _ in $(seq 1 90); do
  if curl -fsS http://localhost:18080/actuator/health >/dev/null 2>&1; then
    gateway_ok=true
    break
  fi
  sleep 2
done
if ! $gateway_ok; then
  echo "[warn] 网关未就绪，请查看日志"
  dc logs --tail=80 maas-gateway || true
fi

dc ps

case "$MODE" in
  model)
    cat <<'EOF'

批次：基模拉取
  UI: http://localhost:5173
  观察：docker compose logs -f model-puller
  建议先拉小模型，例如 Qwen/Qwen2.5-0.5B-Instruct
  不要拉 7B，当前 WSL/C 盘空间可能不足。
EOF
    ;;
  dataset)
    cat <<'EOF'

批次：数据集导入
  UI: http://localhost:5173
  观察：docker compose logs -f dataset-importer
  建议先导入小 CSV/JSONL。
EOF
    if ! $WITH_SCAN; then
      echo "  扫描/索引未启动；需要时加 --with-scan。"
    fi
    ;;
  image)
    cat <<'EOF'

批次：镜像拉取
  UI: http://localhost:5173
  Registry: http://localhost:15000
  观察：docker compose logs -f image-service
  建议先拉小镜像，例如 busybox:1.36
EOF
    if ! $WITH_SCAN; then
      echo "  镜像扫描未启动；需要时加 --with-scan。"
    fi
    ;;
esac

echo
echo "停止当前批次：bash deploy/scripts/verify-pull-batches.sh down"
