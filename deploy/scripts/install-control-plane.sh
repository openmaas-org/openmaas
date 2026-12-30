#!/usr/bin/env bash
# =============================================================
# install-control-plane.sh —— 多节点部署：管理面（maas-control-plane）
# 用法：
#   curl -fsSL https://gitee.com/maas/maas/raw/main/deploy/scripts/install-control-plane.sh | bash
# 交互：管理面地址 / 管理员密码 / 是否启用内置 registry
# 内容：Postgres + Silo（MinIO 兼容）+ Nacos + Redis + 网关 + 业务服务 + registry:2 + node-service
# =============================================================
set -euo pipefail
REPO_URL="${MAAS_REPO_URL:-https://gitee.com/openmaas-org/openmaas.git}"
# 私有 Gitee：export MAAS_TOKEN=<私人令牌> 后自动注入 clone 鉴权
if [[ -n "${MAAS_TOKEN:-}" && "$REPO_URL" == https://* && "$REPO_URL" != *@* ]]; then
  REPO_URL="https://oauth2:${MAAS_TOKEN}@${REPO_URL#https://}"
fi
DIR="${MAAS_DIR:-/opt/maas-control-plane}"

echo "=========================================="
echo "  AI-MaaS 管理面部署（maas-control-plane）"
echo "=========================================="

command -v docker >/dev/null 2>&1 || { echo "未检测到 Docker，请先安装"; exit 1; }
docker compose version >/dev/null 2>&1 || { echo "需要 Docker Compose v2"; exit 1; }

read -rp "管理面访问地址 [http://localhost:18080]: " GATEWAY; GATEWAY="${GATEWAY:-http://localhost:18080}"
read -rsp "管理员密码（至少 8 位，留空自动生成）: " ADMIN_PASSWORD; echo
if [[ -z "$ADMIN_PASSWORD" ]]; then
  ADMIN_PASSWORD="$(head -c 8 /dev/urandom | od -An -tx1 | tr -d ' \n')"
  echo "已生成初始管理员密码：$ADMIN_PASSWORD"
fi
if [[ ${#ADMIN_PASSWORD} -lt 8 || "$ADMIN_PASSWORD" == "admin" ]]; then
  echo "错误：管理员密码至少 8 位且不得为 admin"; exit 1
fi
read -rp "启用内置镜像仓库（多节点复用镜像）(Y/n): " USE_REG; USE_REG="${USE_REG:-Y}"
read -rp "仓库类型 [zot/distribution]: " REG_PROVIDER; REG_PROVIDER="${REG_PROVIDER:-zot}"
USE_TLS="${MAAS_REGISTRY_SCHEME:-http}"
if [[ "${USE_REG,,}" == "y" && "$REG_PROVIDER" != "distribution" ]]; then
  read -rp "启用 registry TLS（自签 CA，推荐生产；需节点信任）(y/N): " USE_TLS_ANS
  [[ "${USE_TLS_ANS,,}" == "y" ]] && USE_TLS="https"
fi
HOST_IP_ADDR=$(hostname -I 2>/dev/null | awk '{print $1}')

# ---------- 获取代码 ----------
if [[ ! -d "$DIR" ]]; then
  git clone --depth 1 "$REPO_URL" "$DIR"
else
  git -C "$DIR" pull --ff-only || true
fi
cd "$DIR/deploy/docker-compose"

# ---------- 配置 ----------
[[ -f .env ]] || cp .env.example .env

# 共享主机 IP + 生产密钥自动生成
HOST_IP="$(printf '%s' "$GATEWAY" | sed -E 's#^[a-zA-Z]+://##; s#/.*$##; s#:[0-9]+$##')"
set_env() {
  local key="$1" val="$2"
  if grep -q "^${key}=" .env 2>/dev/null; then sed -i "s#^${key}=.*#${key}=${val}#" .env; else printf '%s=%s\n' "$key" "$val" >> .env; fi
}
gen_secret() { head -c 32 /dev/urandom | od -An -tx1 | tr -d ' \n'; }
get_env() { grep -E "^$1=" .env 2>/dev/null | head -1 | cut -d= -f2-; }
[[ -n "$HOST_IP" ]] && set_env MAAS_HOST_IP "$HOST_IP"
set_env ADMIN_INITIAL_PASSWORD "$ADMIN_PASSWORD"
set_env GATEWAY_PASSWORD ""          # 禁用网关静态账号，登录统一走 admin-service
[[ -z "$(get_env MAAS_SECRET_KEY)" ]] && set_env MAAS_SECRET_KEY "$(gen_secret)"
[[ -z "$(get_env GATEWAY_JWT_SECRET)" ]] && set_env GATEWAY_JWT_SECRET "$(gen_secret)"
[[ -z "$(get_env MAAS_REGISTRY_HTTP_SECRET)" ]] && set_env MAAS_REGISTRY_HTTP_SECRET "$(gen_secret)"
[[ -z "$(get_env MAAS_INTERNAL_TOKEN)" ]] && set_env MAAS_INTERNAL_TOKEN "$(gen_secret)"
[[ -z "$(get_env MAAS_RELEASE_TAG)" ]] && set_env MAAS_RELEASE_TAG "${MAAS_RELEASE_TAG:-0.1.0}"
existing_agent="$(get_env MAAS_AGENT_IMAGE)"
agent_tag="${existing_agent##*:}"; [[ -z "$agent_tag" || "$agent_tag" == "$existing_agent" ]] && agent_tag="0.4.8"
[[ -n "$HOST_IP" ]] && set_env MAAS_AGENT_IMAGE "${HOST_IP}:15000/maas/node-agent:${agent_tag}"

echo "已生成/校验密钥与 MAAS_HOST_IP=$HOST_IP"
if [[ "${USE_REG,,}" == "y" ]]; then
  echo "MAAS_ENABLE_REGISTRY=true" >> .env
  echo "MAAS_REGISTRY_PORT=5000" >> .env
fi
if [[ "$USE_TLS" == "https" ]]; then
  sed -i "s#^MAAS_REGISTRY_SCHEME=.*#MAAS_REGISTRY_SCHEME=https#" .env 2>/dev/null || echo "MAAS_REGISTRY_SCHEME=https" >> .env
  sed -i "s#^MAAS_ZOT_CONFIG=.*#MAAS_ZOT_CONFIG=../registry/zot-config-tls.json#" .env 2>/dev/null || echo "MAAS_ZOT_CONFIG=../registry/zot-config-tls.json" >> .env
  echo "[0/2] 生成 registry TLS 证书（自签 CA）"
  bash "$DIR/deploy/scripts/gen-registry-cert.sh" --host "${HOST_IP_ADDR:-127.0.0.1}" || {
    echo "[error] 证书生成失败，回退 HTTP"; USE_TLS="http"
    sed -i "s#^MAAS_REGISTRY_SCHEME=.*#MAAS_REGISTRY_SCHEME=http#" .env 2>/dev/null || true
    sed -i "s#^MAAS_ZOT_CONFIG=.*#MAAS_ZOT_CONFIG=../registry/zot-config.json#" .env 2>/dev/null || true
  }
fi

# ---------- 启动管理面（含基础设施 + 服务 + 可选 registry） ----------
echo "[1/2] 构建并启动管理面（首次较慢）"
PROFILE_ARGS=()
if [[ "${USE_REG,,}" == "y" ]]; then
  if [[ "$REG_PROVIDER" == "distribution" ]]; then
    PROFILE_ARGS+=(--profile registry-dist)
    echo "  内置 registry(distribution): 已启用（${MAAS_REGISTRY_DIST_IMAGE:-registry:3.1.2}；节点需 insecure-registries 指向 <管理节点IP>:15000）"
    echo "  注：distribution 暂不支持本脚本的 TLS；如需 TLS 请选 zot 或自建 HTTPS。"
  else
    PROFILE_ARGS+=(--profile registry)
    if [[ "$USE_TLS" == "https" ]]; then
      echo "  内置 registry(zot, TLS): 已启用（节点将自动信任自签 CA）"
    else
      echo "  内置 registry(zot, HTTP): 已启用（节点需 insecure-registries 指向 <管理节点IP>:15000）"
    fi
  fi
fi
docker compose -f compose/management.yml "${PROFILE_ARGS[@]}" up -d --build

# 可选：启用 registry 后构建并推送 node-agent 多架构（计算节点可直接拉取）
if [[ "${USE_REG,,}" == "y" && -f "$DIR/deploy/scripts/build-components.sh" ]]; then
  read -rp "现在构建并推送 node-agent 多架构镜像？（需 buildx/QEMU）(y/N): " BUILD_AGENT
  if [[ "${BUILD_AGENT,,}" == "y" ]]; then
    MAAS_REGISTRY_SCHEME="$USE_TLS" MAAS_REGISTRY_CA_FILE="$DIR/deploy/docker-compose/registry/certs/ca.crt" \
      bash "$DIR/deploy/scripts/build-components.sh" --role node-agent \
      --registry "${HOST_IP_ADDR:-127.0.0.1}:15000" --scheme "$USE_TLS" \
      --platform "${MAAS_PLATFORMS:-linux/amd64,linux/arm64}" --push
  fi
fi

# ---------- 输出节点接入信息 ----------
echo "[2/2] 完成"
echo "管理面地址 : $GATEWAY"
HOST_IP=$(hostname -I 2>/dev/null | awk '{print $1}')
echo "计算节点接入："
echo "  curl -fsSL https://gitee.com/maas/maas/raw/main/deploy/scripts/install-node-agent.sh | bash"
echo "  控制面地址: ${HOST_IP:-<管理节点IP>}:18080"
