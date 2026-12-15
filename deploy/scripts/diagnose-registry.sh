#!/usr/bin/env bash
# =============================================================
# diagnose-registry.sh —— 计算节点侧 registry 拉取根因诊断
# 用法：bash diagnose-registry.sh <registry-host:port> [control-host:port]
# 检查：代理、no_proxy、连通性、insecure-registries、Docker 环境、架构
# 说明：跨节点拉取失败多与节点侧网络/代理/Docker 环境有关，与 registry 软件无关。
# =============================================================
set -uo pipefail
REG="${1:-}"
CTRL="${2:-}"
if [[ -z "$REG" ]]; then echo "用法: bash diagnose-registry.sh <registry-host:port> [control-host:port]"; exit 1; fi
HOST="${REG%%:*}"
echo "=========================================="
echo " registry 诊断: $REG   （架构 $(uname -m)）"
echo "=========================================="

echo "1) 代理环境变量"
env | grep -i _proxy || echo "   (无代理变量)"
echo "2) 连通性"
nc -vz "$HOST" "${REG##*:}" 2>&1 | tail -1
echo "3) curl /v2/（直连，绕过代理）"
curl --noproxy '*' -s -o /dev/null -w "   status=%{http_code}\n" -m 5 "http://$REG/v2/" || echo "   curl 失败"
echo "4) Docker 是否信任该 HTTP registry"
docker info 2>/dev/null | sed -n '/Insecure Registries/,+3p' | grep -q "$REG" && echo "   yes" || echo "   no（需加入 insecure-registries 并重启 Docker）"
echo "5) Docker 环境"
docker info 2>/dev/null | grep -iE "Operating System|Docker Desktop|Server Version" | sed 's/^/   /'
echo "6) 实际拉取测试"
docker pull "${MAAS_AGENT_IMAGE:-$REG/maas/node-agent:${MAAS_RELEASE_TAG:-latest}}" 2>&1 | tail -2 | sed 's/^/   /'
if [[ -n "$CTRL" ]]; then
  echo "7) 控制面健康（绕过代理）"
  curl --noproxy '*' -s -o /dev/null -w "   status=%{http_code}\n" -m 5 "http://$CTRL/actuator/health" || echo "   失败"
fi
echo "=========================================="
cat <<'EOF'
如出现：
- 代理相关（http_proxy/https_proxy/Squid「Forwarding failure」）→ unset *_proxy，或将 192.0.2.0/24 加入 no_proxy
- HTTPS->HTTP 错误 → 配置 insecure-registries 并重启 Docker
- Connect failed 且 insecure=yes → Docker 在 Desktop/VM 内，改用 MAAS_SRC_DIR 本地构建或 MAAS_IMAGE_TAR 离线导入
- 架构不符（exec format error）→ 多架构推送或节点本地构建
EOF
