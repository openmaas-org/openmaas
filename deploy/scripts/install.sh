#!/usr/bin/env bash
# =============================================================
# install.sh —— 单机一键部署（maas = 控制面 + 本机 node-agent）
# 用法：curl -fsSL https://gitee.com/maas/maas/raw/main/deploy/scripts/install.sh | bash
# 交互：部署模式 / 管理面地址 / 管理员密码 / GPU（自动检测）
# =============================================================
set -euo pipefail
REPO_URL="${MAAS_REPO_URL:-https://gitee.com/openmaas-org/openmaas.git}"
# 私有 Gitee：export MAAS_TOKEN=<私人令牌> 后自动注入 clone 鉴权
if [[ -n "${MAAS_TOKEN:-}" && "$REPO_URL" == https://* && "$REPO_URL" != *@* ]]; then
  REPO_URL="https://oauth2:${MAAS_TOKEN}@${REPO_URL#https://}"
fi
DIR="${MAAS_DIR:-/opt/maas}"

echo "=========================================="
echo "  AI-MaaS 单机部署（控制面 + 本机节点代理）"
echo "=========================================="

# ---------- 依赖检测 ----------
command -v docker >/dev/null 2>&1 || { echo "未检测到 Docker，请先安装：https://docs.docker.com/engine/install/"; exit 1; }
docker compose version >/dev/null 2>&1 || { echo "需要 Docker Compose v2"; exit 1; }

# ---------- 环境探测 ----------
bash "$(dirname "$0")/detect-env.sh" || true

# ---------- 交互 ----------
read -rp "管理面访问地址 [http://localhost:18080]: " GATEWAY; GATEWAY="${GATEWAY:-http://localhost:18080}"
read -rsp "管理员密码（至少 8 位，留空自动生成）: " ADMIN_PASSWORD; echo
if [[ -z "$ADMIN_PASSWORD" ]]; then
  ADMIN_PASSWORD="$(head -c 8 /dev/urandom | od -An -tx1 | tr -d ' \n')"
  echo "已生成初始管理员密码：$ADMIN_PASSWORD"
fi
if [[ ${#ADMIN_PASSWORD} -lt 8 || "$ADMIN_PASSWORD" == "admin" ]]; then
  echo "错误：管理员密码至少 8 位且不得为 admin"; exit 1
fi

# ---------- 获取代码 ----------
if [[ ! -d "$DIR" ]]; then
  echo "[1/5] 拉取代码 -> $DIR"
  git clone --depth 1 "$REPO_URL" "$DIR"
else
  echo "[1/5] 更新代码"; git -C "$DIR" pull --ff-only || true
fi
cd "$DIR/deploy/docker-compose"

# ---------- 生成 .env ----------
echo "[2/5] 生成部署配置"
[[ -f .env ]] || cp .env.example .env

# 共享主机 IP（由管理面地址推导）：只改这一个，其他地址自动派生
HOST_IP="$(printf '%s' "$GATEWAY" | sed -E 's#^[a-zA-Z]+://##; s#/.*$##; s#:[0-9]+$##')"
set_env() {  # set_env KEY VALUE（存在则替换，否则追加）
  local key="$1" val="$2"
  if grep -q "^${key}=" .env 2>/dev/null; then
    sed -i "s#^${key}=.*#${key}=${val}#" .env
  else
    printf '%s=%s\n' "$key" "$val" >> .env
  fi
}
gen_secret() { head -c 32 /dev/urandom | od -An -tx1 | tr -d ' \n'; }
get_env() { grep -E "^$1=" .env 2>/dev/null | head -1 | cut -d= -f2-; }
[[ -n "$HOST_IP" ]] && set_env MAAS_HOST_IP "$HOST_IP"
set_env ADMIN_INITIAL_PASSWORD "$ADMIN_PASSWORD"
set_env GATEWAY_PASSWORD ""          # 禁用网关静态账号，登录统一走 admin-service

# 生产密钥：为空则生成随机值（统一密钥/JWT/registry/internal）
for kv in "MAAS_SECRET_KEY:GATEWAY_JWT_SECRET" ; do :; done
[[ -z "$(get_env MAAS_SECRET_KEY)" ]] && set_env MAAS_SECRET_KEY "$(gen_secret)"
[[ -z "$(get_env GATEWAY_JWT_SECRET)" ]] && set_env GATEWAY_JWT_SECRET "$(gen_secret)"
[[ -z "$(get_env MAAS_REGISTRY_HTTP_SECRET)" ]] && set_env MAAS_REGISTRY_HTTP_SECRET "$(gen_secret)"
[[ -z "$(get_env MAAS_INTERNAL_TOKEN)" ]] && set_env MAAS_INTERNAL_TOKEN "$(gen_secret)"
[[ -z "$(get_env MAAS_RELEASE_TAG)" ]] && set_env MAAS_RELEASE_TAG "${MAAS_RELEASE_TAG:-0.1.0}"
existing_agent="$(get_env MAAS_AGENT_IMAGE)"
agent_tag="${existing_agent##*:}"; [[ -z "$agent_tag" || "$agent_tag" == "$existing_agent" ]] && agent_tag="0.4.8"
[[ -n "$HOST_IP" ]] && set_env MAAS_AGENT_IMAGE "${HOST_IP}:15000/maas/node-agent:${agent_tag}"

echo "[2/5] 已生成/校验密钥与 MAAS_HOST_IP=$HOST_IP"

# ---------- 构建/启动 ----------
echo "[3/5] 构建并启动（首次较慢）"
docker compose up -d --build

# ---------- 本机节点代理 ----------
echo "[4/5] 启动本机 node-agent"
MAAS_CONTROL_HOST="${GATEWAY}" bash "$DIR/deploy/scripts/install-node-agent.sh" --local

# ---------- 完成 ----------
echo "[5/5] 完成"
echo "访问：$GATEWAY   账号：admin（首次登录需修改密码）"
