#!/usr/bin/env bash
# =============================================================
# （可选）初始化 Docker Swarm overlay 网络
# 说明：默认的“分离部署”采用“运行时直连管理面宿主端口（WS + S3）”，无需 overlay。
#       仅在希望容器名互通的场景下使用本脚本。
# 用法：
#   管理节点：bash scripts/setup-overlay-network.sh manager <管理节点IP>
#   工作节点：bash scripts/setup-overlay-network.sh worker  <管理节点IP>
# =============================================================
set -euo pipefail

MODE="${1:-manager}"
MANAGER_IP="${2:-192.0.2.100}"

case "$MODE" in
  manager)
    echo "初始化 Swarm 集群（advertise-addr=${MANAGER_IP}）..."
    docker swarm init --advertise-addr "$MANAGER_IP" || echo "[提示] 已是 Swarm 管理节点？"
    echo "创建 overlay 网络 ai-maas-overlay ..."
    docker network create -d overlay --attachable ai-maas-overlay || echo "[提示] 网络可能已存在"
    echo "工作节点加入令牌（docker swarm join-token worker）："
    docker swarm join-token worker
    ;;
  worker)
    echo "请复制管理节点输出的 docker swarm join --token <TOKEN> ${MANAGER_IP}:2377 命令并在本机执行"
    ;;
  *)
    echo "用法: $0 {manager|worker} [管理节点IP]"
    exit 1
    ;;
esac
