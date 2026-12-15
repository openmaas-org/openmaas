#!/usr/bin/env bash
# =============================================================
# 部署管理面（中间件 + Java 业务服务 + 网关）
# 用法：bash scripts/deploy-management.sh
# =============================================================
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
MANAGEMENT_DIR="$SCRIPT_DIR/../management"

command -v docker >/dev/null 2>&1 || { echo "[错误] 未安装 Docker"; exit 1; }
docker compose version >/dev/null 2>&1 || { echo "[错误] 需要 Docker Compose v2（docker compose）"; exit 1; }

cd "$MANAGEMENT_DIR"
if [ ! -f .env ]; then
  echo "[提示] 未找到 management/.env，从 .env.example 复制（请按需修改口令）"
  cp .env.example .env
fi

echo "===== 启动管理面 ====="
docker compose up -d --build

echo "===== 等待网关就绪 ====="
gateway_ok=0
for _ in $(seq 1 60); do
  if curl -sf http://127.0.0.1:18080/actuator/health >/dev/null 2>&1; then gateway_ok=1; break; fi
  sleep 2
done
[ "$gateway_ok" = "1" ] && echo "[OK] Gateway 就绪" || echo "[警告] Gateway 尚未就绪，请检查 docker compose logs"

curl -sf http://127.0.0.1:19000/minio/health/live >/dev/null 2>&1 && echo "[OK] MinIO 就绪" || echo "[警告] MinIO 尚未就绪"

HOST_IP="$(hostname -I 2>/dev/null | awk '{print $1}')"
echo "===== 管理面部署完成 ====="
echo "网关地址      : http://${HOST_IP:-127.0.0.1}:18080"
echo "MinIO Console : http://${HOST_IP:-127.0.0.1}:19001"
echo "MinIO S3 API  : http://${HOST_IP:-127.0.0.1}:19000"
echo "Nacos 控制台  : http://${HOST_IP:-127.0.0.1}:18848/nacos"
echo "拆分部署时，请在算力节点 runtime/.env 中设置 MANAGEMENT_HOST=${HOST_IP:-<管理节点IP>}"
