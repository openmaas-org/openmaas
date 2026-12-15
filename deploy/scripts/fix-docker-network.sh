#!/usr/bin/env bash
# =============================================================
# fix-docker-network.sh —— 修复休眠/挂起后 Docker 容器出网异常（宿主机可达但容器不通）
#
# 用法：sudo bash deploy/scripts/fix-docker-network.sh
# 行为：开启 ip_forward → 重启 Docker（重建 docker0/NAT）→ 重启 maas-node-agent。
# =============================================================
set -euo pipefail

echo "[fix] net.ipv4.ip_forward=1"
sudo sysctl -w net.ipv4.ip_forward=1 >/dev/null || true
if [[ -d /etc/sysctl.d ]]; then
  echo 'net.ipv4.ip_forward=1' | sudo tee /etc/sysctl.d/99-maas-ip-forward.conf >/dev/null 2>&1 || true
fi

echo "[fix] 重启 Docker（重建网桥/NAT 规则）"
sudo systemctl restart docker 2>/dev/null || sudo service docker restart 2>/dev/null || {
  echo "[error] Docker 重启失败，请手动检查"; exit 1; }

echo "[fix] 等待 Docker 就绪"
for _ in $(seq 1 20); do
  docker info >/dev/null 2>&1 && break
  sleep 2
done

if docker ps -a --format '{{.Names}}' | grep -q '^maas-node-agent$'; then
  echo "[fix] 重启 maas-node-agent"
  docker restart maas-node-agent >/dev/null 2>&1 || true
fi

echo "[fix] 完成。验证：bash deploy/scripts/diagnose-node-network.sh"
