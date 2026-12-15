#!/usr/bin/env bash
# =============================================================
# diagnose-node-network.sh —— 计算节点网络/registry 诊断
#
# 用法：bash deploy/scripts/diagnose-node-network.sh [<control-host:port>] [<registry-host:port>]
# 未传参时从 maas-node-agent 容器环境推导（MAAS_HUB_URL / MAAS_REGISTRY/AGENT_IMAGE）。
# 检查：宿主→控制面、容器→控制面、ip_forward、docker0、MASQUERADE、registry 信任、容器→registry。
# =============================================================
set -uo pipefail

CONTROL="${1:-}"
REGISTRY="${2:-}"
AGENT_IMAGE=""

if docker ps --format '{{.Names}}' | grep -q '^maas-node-agent$'; then
  hub="$(docker inspect maas-node-agent --format '{{range .Config.Env}}{{println .}}{{end}}' | sed -n 's#^MAAS_HUB_URL=##p' | head -1)"
  [[ -z "$CONTROL" && -n "$hub" ]] && CONTROL="$(printf '%s' "$hub" | sed -E 's#^ws://##; s#/.*$##')"
  img="$(docker inspect maas-node-agent --format '{{range .Config.Env}}{{println .}}{{end}}' | sed -n 's#^MAAS_AGENT_IMAGE=##p' | head -1)"
  [[ -n "$img" ]] && AGENT_IMAGE="$img"
  [[ -z "$REGISTRY" && -n "$img" ]] && REGISTRY="$(printf '%s' "$img" | sed -E 's#^https?://##; s#/.*$##')"
fi
CONTROL="${CONTROL:-localhost:18080}"
REGISTRY="${REGISTRY:-$(printf '%s' "$CONTROL" | cut -d: -f1):15000}"

echo "== 目标 =="
echo "  control  : $CONTROL"
echo "  registry : $REGISTRY"
echo "  agent    : ${AGENT_IMAGE:-（未运行）}"

rc=0
check() { # check <desc> <cmd...>
  local desc="$1"; shift
  if "$@" >/dev/null 2>&1; then echo "[ok]   $desc"; else echo "[FAIL] $desc"; rc=1; fi
}

echo "== 宿主机 =="
check "宿主→控制面 http://$CONTROL/actuator/health" curl -fsS -m 5 "http://$CONTROL/actuator/health"
echo "  ip_forward      : $(sysctl -n net.ipv4.ip_forward 2>/dev/null || echo '?')"
echo "  docker0         : $(ip -4 addr show docker0 2>/dev/null | awk '/inet /{print $2}' || echo '无')"

if command -v iptables >/dev/null 2>&1; then
  if sudo -n iptables -t nat -S POSTROUTING 2>/dev/null | grep -qi masquerade; then
    echo "[ok]   iptables MASQUERADE 存在"
  else
    echo "[warn] 未检测到 MASQUERADE（或需 sudo）：容器可能无出网 NAT"
  fi
fi

if docker ps --format '{{.Names}}' | grep -q '^maas-node-agent$'; then
  echo "== 容器 =="
  if docker exec maas-node-agent curl -fsS -m 5 "http://$CONTROL/actuator/health" >/dev/null 2>&1; then
    echo "[ok]   容器→控制面正常"
  else
    echo "[FAIL] 容器→控制面失败（宿主机正常则为 Docker 桥接/NAT 问题）"; rc=1
  fi
  if docker exec maas-node-agent curl -fsS -m 5 "http://$REGISTRY/v2/" >/dev/null 2>&1; then
    echo "[ok]   容器→registry(HTTP) 正常"
  else
    echo "[warn] 容器→registry(HTTP) 失败：可能 registry 未信任或网络异常"
  fi
fi

echo "== registry 信任（Docker daemon） =="
if docker info 2>/dev/null | sed -n '/Insecure Registries/,/Registry Mirrors/p' | grep -q "$REGISTRY"; then
  echo "[ok]   $REGISTRY 已列入 insecure-registries"
else
  echo "[warn] $REGISTRY 未列入 insecure-registries（HTTP registry 需配置；自更新会失败）"
  echo "       修复：重跑一键接入并加 --yes，或 echo '{\"insecure-registries\":[\"$REGISTRY\"]}' | sudo tee /etc/docker/daemon.json && sudo systemctl restart docker"
fi

echo ""
if [[ $rc -ne 0 ]]; then
  echo "结论：检测到问题。若为『宿主正常、容器不通』→ 运行 sudo bash deploy/scripts/fix-docker-network.sh"
  exit 1
fi
echo "结论：未发现明显网络问题。"
