#!/usr/bin/env bash
# =============================================================
# install-node-agent.sh —— 计算节点接入（maas-node-agent）
# 用法：
#   curl -fsSL <base>/install-node-agent.sh | \
#     MAAS_SCRIPT_BASE_URL=<base> MAAS_CONTROL_HOST=<IP:18080> MAAS_REGISTRY=<IP:15000> \
#     MAAS_BOOTSTRAP_TOKEN=<token> bash
# 可选参数/环境变量：
#   --control <host:port>   控制面地址（宿主机可达，默认交互）
#   --token <bootstrap>     节点注册 token
#   --name <name>           节点名称（默认宿主 hostname）
#   --registry <host:port>  组件镜像 registry（默认 <控制面主机>:15000）
#   --local                 本机模式（控制面 localhost:18080）
#   --yes                   自动配置 insecure-registries（写 daemon.json 并重启 Docker）
#   --image <ref>           指定 node-agent 镜像（含 tag/digest）
#   --print-image           仅打印解析出的镜像并退出
#   MAAS_AGENT_IMAGE        期望镜像（优先；tag 即版本）
#   MAAS_RELEASE_TAG        平台发布版本（未显式指定镜像时的默认 tag）
#   --dry-run               仅打印解析结果
#   MAAS_SRC_DIR            源码目录（registry 不可用时本地构建 node-agent）
#   MAAS_SCRIPT_DIR         本地脚本目录（离线/CI）
#   MAAS_TOKEN              Gitee 私人令牌（私有 raw 鉴权）
#   MAAS_OFFLINE=1          离线：本地已有镜像则不再拉取（默认联网强制对齐最新）
#
# 行为：默认按期望镜像**强制拉取并对齐**（新接入与重连均升级到最新），不再“存在即跳过”。
# =============================================================
set -euo pipefail
# 任意未捕获错误显式报错并定位行号，避免静默退出
trap 'echo "[error] install-node-agent 在第 ${LINENO} 行失败（退出码 $?）" >&2' ERR
SCRIPT_VERSION="install-node-agent/2026.09.30"
# 服务端注入默认（由控制面在脚本头部写入；脚本参数/环境变量优先级更高）
INJECTED_CONTROL_HOST="${INJECTED_CONTROL_HOST:-}"
INJECTED_REGISTRY="${INJECTED_REGISTRY:-}"
INJECTED_REGISTRY_SCHEME="${INJECTED_REGISTRY_SCHEME:-http}"
INJECTED_SCRIPT_BASE_URL="${INJECTED_SCRIPT_BASE_URL:-}"
INJECTED_BOOTSTRAP_TOKEN="${INJECTED_BOOTSTRAP_TOKEN:-}"
INJECTED_AGENT_IMAGE="${INJECTED_AGENT_IMAGE:-}"
INJECTED_AGENT_VERSION="${INJECTED_AGENT_VERSION:-}"
MAAS_RELEASE_TAG="${MAAS_RELEASE_TAG:-}"
MAAS_RAW_BASE="${MAAS_RAW_BASE:-https://gitee.com/openmaas-org/openmaas/raw/main}"
MAAS_SCRIPT_BASE_URL="${MAAS_SCRIPT_BASE_URL:-${INJECTED_SCRIPT_BASE_URL:-${MAAS_RAW_BASE}/deploy/scripts}}"
MAAS_SCRIPT_DIR="${MAAS_SCRIPT_DIR:-}"
MAAS_SRC_DIR="${MAAS_SRC_DIR:-}"
LOCAL_MODE=false
DRY_RUN=false
ASSUME_YES=false
PRINT_IMAGE=false
[[ "${MAAS_ASSUME_YES:-0}" == "1" ]] && ASSUME_YES=true
CONTROL_HOST="${MAAS_CONTROL_HOST:-${INJECTED_CONTROL_HOST}}"
BOOTSTRAP="${MAAS_BOOTSTRAP_TOKEN:-${INJECTED_BOOTSTRAP_TOKEN}}"
NODE_NAME="${MAAS_NODE_NAME:-}"
REGISTRY="${MAAS_REGISTRY:-${INJECTED_REGISTRY}}"
REGISTRY_SCHEME="${MAAS_REGISTRY_SCHEME:-${INJECTED_REGISTRY_SCHEME:-http}}"
NETWORK_MODE="${MAAS_NODE_AGENT_NETWORK:-}"     # 可选 host：agent 用宿主网络（规避桥接 NAT 问题）

while [[ $# -gt 0 ]]; do
  case "$1" in
    --control) CONTROL_HOST="$2"; shift 2;;
    --token) BOOTSTRAP="$2"; shift 2;;
    --name) NODE_NAME="$2"; shift 2;;
    --registry) REGISTRY="$2"; shift 2;;
    --scheme) REGISTRY_SCHEME="$2"; shift 2;;
    --local) LOCAL_MODE=true; shift;;
    --yes) ASSUME_YES=true; shift;;
    --dry-run) DRY_RUN=true; shift;;
    --image) MAAS_AGENT_IMAGE="$2"; shift 2;;
    --print-image) PRINT_IMAGE=true; shift;;
    *) echo "unknown arg: $1"; exit 1;;
  esac
done

# --print-image：仅解析并打印期望镜像（不做任何校验/副作用）
if $PRINT_IMAGE; then
  _reg="${MAAS_REGISTRY:-${INJECTED_REGISTRY:-}}"
  if [[ -z "$_reg" ]]; then
    _ctrl="${CONTROL_HOST:-${INJECTED_CONTROL_HOST:-}}"; _ctrl="${_ctrl#http://}"; _ctrl="${_ctrl#https://}"
    [[ -n "$_ctrl" ]] && _reg="${_ctrl%%:*}:15000"
  fi
  _img="${MAAS_AGENT_IMAGE:-${MAAS_NODE_AGENT_IMAGE:-${INJECTED_AGENT_IMAGE:-}}}"
  [[ -z "$_img" ]] && _img="${_reg}/maas/node-agent:${MAAS_AGENT_VERSION:-${INJECTED_AGENT_VERSION:-${MAAS_RELEASE_TAG:-latest}}}"
  echo "$_img"; exit 0
fi

# 带鉴权下载（私有 Gitee：--oauth2-bearer，失败回退 ?access_token=）
maas_fetch() {  # maas_fetch <url> <outfile>
  local url="$1" out="$2"
  if [[ -n "${MAAS_TOKEN:-}" ]]; then
    curl -fsSL --oauth2-bearer "$MAAS_TOKEN" "$url" -o "$out" 2>/dev/null && return 0
    curl -fsSL "${url}?access_token=${MAAS_TOKEN}" -o "$out" 2>/dev/null && return 0
    return 1
  fi
  curl -fsSL "$url" -o "$out"
}

# 交互读取：优先 /dev/tty，避免 `curl | bash` 时从脚本流读取
prompt() {  # prompt <var-name> <text> <default>
  local __var="$1" __text="$2" __def="$3" __val=""
  if [[ -r /dev/tty ]]; then
    read -rp "$__text" __val < /dev/tty || true
  fi
  [[ -z "$__val" ]] && __val="$__def"
  printf -v "$__var" '%s' "$__val"
}

if $LOCAL_MODE; then
  [[ -z "$CONTROL_HOST" ]] && CONTROL_HOST="localhost:18080"
  [[ -z "$NODE_NAME" ]] && NODE_NAME="local-1"
else
  if [[ -z "$CONTROL_HOST" ]]; then
    echo "提示：控制面地址必须是本机可访问的宿主机 IP 与网关端口（如 192.0.2.10:18080），不要使用容器服务名。"
    prompt CONTROL_HOST "控制面地址（如 192.0.2.10:18080）: " ""
  fi
  [[ -z "$NODE_NAME" ]] && prompt NODE_NAME "节点名称 [$(hostname)]: " "$(hostname)"
fi
if [[ -z "$BOOTSTRAP" ]]; then
  if [[ -r /dev/tty ]]; then
    prompt BOOTSTRAP "节点 bootstrap token: " ""
  fi
  if [[ -z "$BOOTSTRAP" ]]; then
    echo "[error] 缺少 bootstrap token：可通过 --token、MAAS_BOOTSTRAP_TOKEN 或使用控制面下发的 join 命令提供" >&2
    exit 1
  fi
fi
CONTROL_HOST="${CONTROL_HOST#http://}"; CONTROL_HOST="${CONTROL_HOST#https://}"
CONTROL_HOST_ONLY="${CONTROL_HOST%%:*}"
[[ -z "$REGISTRY" ]] && REGISTRY="${CONTROL_HOST_ONLY}:15000"
ARCH="$(uname -m 2>/dev/null || echo unknown)"

validate_endpoint() {  # validate_endpoint <label> <host:port>
  local label="$1" value="$2" host="${2%%:*}"
  if [[ ! "$host" =~ ^[0-9.]+$ && "$host" != "localhost" && -n "$host" ]]; then
    echo "[warn] $label 使用的主机名可能是容器名：$host（跨节点请使用宿主机 IP，如 192.0.2.10）"
  fi
  if [[ "$host" == "localhost" && "$LOCAL_MODE" != "true" && "$label" == *registry* ]]; then
    echo "[warn] registry 为 localhost：计算节点将无法拉取，请改为宿主机 IP"
  fi
}
validate_endpoint "控制面地址" "$CONTROL_HOST"
validate_endpoint "registry" "$REGISTRY"

echo "=========================================="
echo "  节点代理安装（$SCRIPT_VERSION）"
echo "  主机架构   : $ARCH"
echo "  控制面地址 : $CONTROL_HOST"
echo "  节点名称   : $NODE_NAME"
echo "  镜像仓库   : $REGISTRY"
echo "  脚本基址   : ${MAAS_SCRIPT_DIR:-$MAAS_SCRIPT_BASE_URL}"
echo "=========================================="

if $DRY_RUN; then
  echo "[dry-run] 解析完成，未执行任何变更。"
  exit 0
fi

# ---------- 依赖检测 ----------
if ! command -v docker >/dev/null 2>&1; then
  echo "未检测到 Docker，尝试安装..."
  curl -fsSL https://get.docker.com | sh
  systemctl enable --now docker || true
fi

# ---------- insecure registry 保障（HTTP registry，非阻断） ----------
registry_insecure_configured() {
  local host="${REGISTRY%%:*}"
  [[ "$host" == "localhost" || "$host" == "127.0.0.1" ]] && return 0
  docker info 2>/dev/null | sed -n '/Insecure Registries/,/Registry Mirrors/p' | grep -q "$REGISTRY"
}
is_docker_desktop() {
  docker info 2>/dev/null | grep -qi "Docker Desktop"
}
is_local_registry() {
  local host="${REGISTRY%%:*}"
  [[ "$host" == "localhost" || "$host" == "127.0.0.1" ]] && return 0
  hostname -I 2>/dev/null | tr ' ' '\n' | grep -qx "$host"
}
confirm_restart_docker() {
  # 重启 Docker 可能影响在跑容器：默认需确认；MAAS_RESTART_DOCKER=yes 可跳过（自动化）
  if [[ "${MAAS_RESTART_DOCKER:-}" == "yes" ]]; then return 0; fi
  if [[ -r /dev/tty ]]; then
    local ans
    read -rp "即将重启 Docker（可能中断正在运行的容器），确认？[y/N]: " ans < /dev/tty || true
    [[ "$ans" =~ ^[Yy]$ ]]
  else
    return 1
  fi
}
daemon_json_valid() {
  python3 -m json.tool "$1" >/dev/null 2>&1
}

# 生成合并后的 daemon.json 到 stdout（保留既有键；非法输入丢弃）
merge_daemon_json() {  # merge_daemon_json <infile|->
  local infile="$1"
  python3 - "$infile" "$REGISTRY" <<'PYINNER'
import json, sys
infile, reg = sys.argv[1], sys.argv[2]
data = {}
if infile and infile != "-":
    try:
        with open(infile) as f:
            loaded = json.load(f)
        data = loaded if isinstance(loaded, dict) else {}
    except FileNotFoundError:
        data = {}
    except Exception:
        sys.stderr.write("[warn] 现有 daemon.json 非法，将重建\n")
        data = {}
lst = data.get("insecure-registries")
if not isinstance(lst, list):
    lst = []
if reg and reg not in lst:
    lst.append(reg)
data["insecure-registries"] = lst
print(json.dumps(data, indent=2, ensure_ascii=False))
PYINNER
}

configure_insecure_registry() {
  local daemon=/etc/docker/daemon.json cur="" tmp ts
  ts="$(date +%s)"; tmp="$(mktemp)"
  if [[ -f "$daemon" ]]; then
    cur="$(mktemp)"; sudo cat "$daemon" > "$cur" 2>/dev/null || true
    if daemon_json_valid "$cur"; then
      sudo cp "$daemon" "$daemon.bak.$ts" && echo "[backup] $daemon.bak.$ts"
    else
      sudo cp "$daemon" "$daemon.invalid.$ts" && echo "[warn] 现有 daemon.json 非法，已备份为 $daemon.invalid.$ts"
    fi
  fi
  if ! merge_daemon_json "${cur:--}" > "$tmp"; then
    echo "[error] 合并 daemon.json 失败"; rm -f "$tmp" "${cur:-}"; return 1
  fi
  if ! daemon_json_valid "$tmp"; then
    echo "[error] 生成的 daemon.json 非法"; rm -f "$tmp" "${cur:-}"; return 1
  fi
  sudo mkdir -p /etc/docker && sudo cp "$tmp" "$daemon" && rm -f "$tmp" "${cur:-}"
  echo "[info] 已写入 $daemon insecure-registries: $REGISTRY"
  if confirm_restart_docker; then
    if ! (sudo systemctl restart docker 2>/dev/null || sudo service docker restart 2>/dev/null); then
      echo "[error] Docker 重启失败，回滚配置..."
      if [[ -f "$daemon.bak.$ts" ]]; then sudo cp "$daemon.bak.$ts" "$daemon"; else sudo rm -f "$daemon"; fi
      sudo systemctl restart docker 2>/dev/null || sudo service docker restart 2>/dev/null || true
      echo "[error] 已回滚；请检查 journalctl -xeu docker 或运行 fix-docker-insecure-registry.sh"
      return 1
    fi
    echo "[info] Docker 已重启"
  else
    echo "[warn] 未重启 Docker。请手动执行后重试：sudo systemctl restart docker"; return 1
  fi
}
insecure_guidance() {
  echo ""
  echo "[error] Docker 未信任该 HTTP registry：$REGISTRY"
  echo "请任选其一后重试："
  echo "  1) 自动配置（会先写入 daemon.json，重启 Docker 前二次确认；需 sudo）："
  echo "       ... | bash -s -- --yes      # 或 MAAS_ASSUME_YES=1"
  echo "  2) 手动配置（合法 JSON；请整体复制）："
  printf '       sudo mkdir -p /etc/docker\n'
  printf '       printf %s\n' "'{\n  "insecure-registries": ["$REGISTRY"]\n}\n'"
  printf '       sudo systemctl restart docker\n'
  echo "     或使用修复工具：sudo bash fix-docker-insecure-registry.sh --registry $REGISTRY"
  if is_local_registry; then
    echo "  3) 本机开发：registry 与本机同机，可直接改用 localhost（免配）："
    echo "       MAAS_REGISTRY=localhost:${REGISTRY##*:} ... bash"
  fi
  echo "  4) 改用 HTTPS+凭据的 registry 并设置 MAAS_REGISTRY=<host:port>"
}

# ---------- TLS registry 信任（https 模式；失败可回退 insecure） ----------
tls_guidance() {
  echo ""
  echo "[error] 无法信任 HTTPS registry：$REGISTRY"
  echo "请任选其一后重试："
  echo "  1) 手动安装 CA："
  echo "       sudo mkdir -p /etc/docker/certs.d/$REGISTRY"
  echo "       curl -fsSL http://${CONTROL_HOST}/api/v1/nodes/install-script/ca.crt | sudo tee /etc/docker/certs.d/$REGISTRY/ca.crt"
  echo "  2) 系统级信任（部分场景需要）："
  echo "       curl -fsSL http://${CONTROL_HOST}/api/v1/nodes/install-script/ca.crt | sudo tee /usr/local/share/ca-certificates/maas-registry.crt && sudo update-ca-certificates"
  echo "  3) 测试环境回退 HTTP：MAAS_REGISTRY_SCHEME=http（并配置 insecure-registries）"
}
install_registry_trust_https() {
  local ca_tmp hostport="$REGISTRY" ca_url
  ca_tmp="$(mktemp)"
  # 优先控制面托管的 ca.crt
  ca_url="http://${CONTROL_HOST}/api/v1/nodes/install-script/ca.crt"
  if ! maas_fetch "$ca_url" "$ca_tmp"; then
    ca_url="${MAAS_SCRIPT_BASE_URL}/ca.crt"
    if ! maas_fetch "$ca_url" "$ca_tmp"; then
      echo "[warn] 无法下载 CA：$ca_url"
      rm -f "$ca_tmp"
      return 1
    fi
  fi
  # 1) Docker Engine / containerd 镜像存储：按 registry 目录信任（无需重启）
  sudo mkdir -p "/etc/docker/certs.d/$hostport"
  sudo cp "$ca_tmp" "/etc/docker/certs.d/$hostport/ca.crt"
  # 2) 系统 CA（供 curl/containerd 等）
  if command -v update-ca-certificates >/dev/null 2>&1; then
    sudo cp "$ca_tmp" /usr/local/share/ca-certificates/maas-registry.crt
    sudo update-ca-certificates >/dev/null 2>&1 || true
  fi
  # 3) containerd（如存在）
  if [[ -d /etc/containerd ]]; then
    sudo mkdir -p "/etc/containerd/certs.d/$hostport"
    sudo cp "$ca_tmp" "/etc/containerd/certs.d/$hostport/ca.crt"
    printf 'server = "https://%s"\n\n[host."https://%s"]\n  ca = "/etc/containerd/certs.d/%s/ca.crt"\n' \
      "$hostport" "$hostport" "$hostport" | sudo tee "/etc/containerd/certs.d/$hostport/hosts.toml" >/dev/null
  fi
  # 4) podman（如存在）
  if command -v podman >/dev/null 2>&1; then
    sudo mkdir -p "/etc/containers/certs.d/$hostport"
    sudo cp "$ca_tmp" "/etc/containers/certs.d/$hostport/ca.crt"
  fi
  rm -f "$ca_tmp"
  echo "[info] 已安装 registry CA 到 certs.d/系统信任：$hostport"
  return 0
}

# ---------- 网络/registry 预检 ----------
host_reaches_control() {
  curl -fsS -m 5 "http://${CONTROL_HOST}/actuator/health" >/dev/null 2>&1
}
container_reaches_control() {
  local net_args=()
  [[ -n "$NETWORK_MODE" ]] && net_args=(--network "$NETWORK_MODE")
  # 用镜像内的 python 探测（node-agent 镜像无 curl）；避免因缺少 curl 造成误判
  docker run --rm "${net_args[@]}" --entrypoint python "$AGENT_IMAGE" -c "
import sys, urllib.request
try:
    sys.exit(0 if urllib.request.urlopen('http://${CONTROL_HOST}/actuator/health', timeout=5).status == 200 else 1)
except Exception:
    sys.exit(1)
" >/dev/null 2>&1
}
ensure_registry_trust() {
  if [[ "$REGISTRY_SCHEME" == "https" ]]; then
    install_registry_trust_https || true
  elif ! registry_insecure_configured; then
    echo "[warn] Docker 未信任 HTTP registry $REGISTRY（HTTP 拉取/自更新会失败）"
    if $ASSUME_YES; then
      configure_insecure_registry || true
    else
      echo "[warn] 重试时加 --yes（或 MAAS_ASSUME_YES=1）以自动写入 insecure-registries"
    fi
  fi
}
preflight_container_network() {
  if ! host_reaches_control; then
    echo "[warn] 宿主机无法访问控制面 http://$CONTROL_HOST（检查网络/DNS/防火墙）"
    return 1
  fi
  if container_reaches_control; then
    echo "[info] 容器出网正常"
    return 0
  fi
  echo "[warn] 容器无法访问控制面（宿主机正常）→ 疑似 Docker 桥接/NAT 异常（休眠/挂起后常见）"
  # 默认不自动重启 Docker（影响面大且易误伤）；确需自动修复时显式开启 MAAS_AUTO_RESTART_DOCKER=1
  if $ASSUME_YES && [[ "${MAAS_AUTO_RESTART_DOCKER:-0}" == "1" ]]; then
    echo "[info] 重启 Docker 以重建网络（MAAS_AUTO_RESTART_DOCKER=1）..."
    sudo systemctl restart docker 2>/dev/null || true
    sleep 5
    if container_reaches_control; then
      echo "[info] 容器出网已恢复"
      return 0
    fi
  fi
  echo "[warn] 容器出网仍异常：请先确认控制面可达（node-agent 镜像无 curl，排查请用 python/urllib）；" \
       "必要时运行 deploy/scripts/fix-docker-network.sh，或设置 MAAS_NODE_AGENT_NETWORK=host 后重试"
  return 1
}
# ---------- 环境探测 ----------
DETECT="$(mktemp)"
if [[ -n "$MAAS_SCRIPT_DIR" && -f "$MAAS_SCRIPT_DIR/detect-env.sh" ]]; then
  cp "$MAAS_SCRIPT_DIR/detect-env.sh" "$DETECT"
elif [[ -f "$(dirname "$0")/detect-env.sh" ]]; then
  cp "$(dirname "$0")/detect-env.sh" "$DETECT"
elif ! maas_fetch "${MAAS_SCRIPT_BASE_URL}/detect-env.sh" "$DETECT"; then
  echo "[warn] 无法获取 detect-env.sh（私有仓库请设置 MAAS_TOKEN 或 MAAS_SCRIPT_BASE_URL），跳过环境探测"
  : > "$DETECT"
fi
VENDOR=""
if [[ -s "$DETECT" ]]; then
  bash "$DETECT" || true
  VENDOR="$(bash "$DETECT" --json 2>/dev/null | sed -n 's/.*"vendor":"\([a-z]*\)".*/\1/p' || true)"
else
  echo "[warn] 未能获取 detect-env（跳过环境探测；不影响部署）"
fi
VENDOR="${VENDOR:-}"   # none/amd/nvidia；空则 node-agent 自动探测
IS_JETSON=false
if [[ -f /etc/nv_tegra_release ]] || grep -qi tegra /proc/device-tree/compatible 2>/dev/null; then
  IS_JETSON=true
  [[ -z "$VENDOR" || "$VENDOR" == "none" ]] && VENDOR="nvidia"
fi
GPU_NAME=""
[[ -r /proc/device-tree/model ]] && GPU_NAME="$(tr -d '\0' < /proc/device-tree/model 2>/dev/null || true)"
if [[ -z "$GPU_NAME" ]]; then
  if command -v nvidia-smi >/dev/null 2>&1; then
    GPU_NAME="$(nvidia-smi --query-gpu=name --format=csv,noheader 2>/dev/null | head -1 || true)"
  elif command -v rocm-smi >/dev/null 2>&1; then
    GPU_NAME="$(rocm-smi --showproductname 2>/dev/null | sed -n 's/.*Card series: *//p' | head -1 || true)"
    [[ -z "$GPU_NAME" || "$GPU_NAME" == "N/A" || "$GPU_NAME" == "Unknown" ]] && GPU_NAME="$(rocm-smi --showproductname --json 2>/dev/null | sed -n 's/.*"Card Series" *: *"\([^"]*\)".*/\1/p' | head -1 || true)"
    case "$GPU_NAME" in N/A|Unknown|n/a) GPU_NAME="" ;; esac
  fi
  if [[ -z "$GPU_NAME" ]] && command -v lspci >/dev/null 2>&1; then
    GPU_NAME="$(lspci 2>/dev/null | grep -Ei 'vga|3d|display' | head -1 | sed 's/.*: //' || true)"
  fi
fi

# ---------- 镜像（本地优先 → 离线包 → 拉取） ----------
# 唯一事实源：控制面注入 INJECTED_AGENT_IMAGE（由 MAAS_AGENT_IMAGE 派生）；env 参数可覆盖；禁止硬编码版本。
AGENT_IMAGE="${MAAS_AGENT_IMAGE:-${MAAS_NODE_AGENT_IMAGE:-${INJECTED_AGENT_IMAGE:-}}}"
if [[ -z "$AGENT_IMAGE" ]]; then
  if [[ -n "${MAAS_AGENT_VERSION:-${INJECTED_AGENT_VERSION:-}}" ]]; then
    AGENT_IMAGE="${REGISTRY}/maas/node-agent:${MAAS_AGENT_VERSION:-${INJECTED_AGENT_VERSION}}"
  else
    echo "[error] 未获取到 node-agent 镜像：控制面应通过 join 命令注入；也可用 --image/MAAS_AGENT_IMAGE 指定" >&2
    exit 1
  fi
fi
AGENT_VERSION="${MAAS_AGENT_VERSION:-${INJECTED_AGENT_VERSION:-}}"
if [[ -z "$AGENT_VERSION" ]]; then
  _agent_ref="${AGENT_IMAGE%%@*}"
  AGENT_VERSION="${_agent_ref##*:}"
fi
echo "[1/4] 准备镜像 $AGENT_IMAGE"
registry_preflight() {  # 返回 0=可达(HTTP 有响应) 1=不可达
  local code
  code="$(curl -s -o /dev/null -w '%{http_code}' -m 5 "http://$REGISTRY/v2/" 2>/dev/null || echo 000)"
  echo "[diag] 宿主 curl http://$REGISTRY/v2/ : $code"
  echo "[diag] docker info insecure : $(docker info 2>/dev/null | sed -n '/Insecure Registries/,+3p' | grep -q "$REGISTRY" && echo yes || echo no)"
  if is_docker_desktop; then
    echo "[diag] 提示：检测到 Docker Desktop，其内部网络可能无法访问宿主 IP。"
  fi
  [[ "$code" =~ ^2[0-9][0-9]$ || "$code" == "401" || "$code" == "403" ]]
}
registry_unreachable_guidance() {
  cat <<EOF

[error] registry 不可达：$REGISTRY（宿主机 curl 无响应）
请任选其一：
  1) 检查网络/防火墙：确保计算节点可访问 $REGISTRY（放通 15000）
  2) 节点本地构建（推荐，绕开 registry）：MAAS_SRC_DIR=<repo> bash install-node-agent.sh ...
  3) 离线导入镜像包：MAAS_IMAGE_TAR=node-agent.tgz bash install-node-agent.sh ...
  4) 若 Docker 运行于 Docker Desktop/VM，宿主 IP 常不可达，请改用 2) 或 3)
EOF
}
# 架构提示：registry 若为 amd64 镜像，非 x86 主机需本地构建/离线导入
if [[ "$ARCH" != "x86_64" && "$ARCH" != "amd64" && -z "$MAAS_SRC_DIR" && -z "${MAAS_IMAGE_TAR:-}" ]]; then
  echo "[warn] 当前架构 $ARCH：若 registry 仅含 amd64 镜像将无法运行；建议 MAAS_SRC_DIR=<repo> 本地构建或 MAAS_IMAGE_TAR 离线导入（arm64）"
fi
# 预检查：daemon.json 非法则告警/自动修复（--yes）
if [[ -f /etc/docker/daemon.json ]] && ! daemon_json_valid /etc/docker/daemon.json; then
  if $ASSUME_YES; then
    echo "[warn] /etc/docker/daemon.json 非法，尝试自动修复..."
    configure_insecure_registry || true
  else
    echo "[warn] /etc/docker/daemon.json 格式非法（会导致 Docker 无法启动）。"
    echo "       修复：sudo bash fix-docker-insecure-registry.sh --registry $REGISTRY   （或加 --yes 自动修复）"
  fi
fi

IMAGE_READY=false
# 1) 显式离线模式且本地已有 → 直接使用（默认联网会强制拉取对齐最新）
if [[ "${MAAS_OFFLINE:-0}" == "1" ]] && docker image inspect "$AGENT_IMAGE" >/dev/null 2>&1; then
  echo "[info] 离线模式：使用本地镜像 $AGENT_IMAGE"
  IMAGE_READY=true
# 2) 提供离线包 → 加载并 retag 为目标引用，绝不拉取
elif [[ -n "${MAAS_IMAGE_TAR:-}" ]]; then
  if [[ ! -f "$MAAS_IMAGE_TAR" ]]; then
    echo "[error] MAAS_IMAGE_TAR 文件不存在：$MAAS_IMAGE_TAR"; exit 1
  fi
  echo "[info] 从离线包加载镜像：$MAAS_IMAGE_TAR"
  if ! LOAD_OUT="$(docker load -i "$MAAS_IMAGE_TAR" 2>&1)"; then
    echo "$LOAD_OUT" | sed 's/^/  /'
    echo "[error] docker load 失败"; exit 1
  fi
  echo "$LOAD_OUT" | sed 's/^/  /'
  LOADED="$(printf '%s\n' "$LOAD_OUT" | sed -n 's/^Loaded image: //p' | head -1)"
  if [[ -z "$LOADED" ]]; then
    LOADED="$(docker images --format '{{.Repository}}:{{.Tag}}' | grep -E "/maas/node-agent:|^maas/node-agent:" | head -1)"
  fi
  if [[ -z "$LOADED" ]]; then
    echo "[error] 无法识别离线包中的 node-agent 镜像"; exit 1
  fi
  docker tag "$LOADED" "$AGENT_IMAGE"
  echo "[info] 已加载并标记为 $AGENT_IMAGE（跳过拉取）"
  IMAGE_READY=true
fi

# 3) 仍无镜像 → 拉取（含 insecure / 源码本地构建回退）
if ! $IMAGE_READY; then
  if [[ "$REGISTRY_SCHEME" == "https" ]]; then
    # TLS：安装 CA（certs.d/系统 CA），失败不阻断，稍后回退 insecure
    install_registry_trust_https || echo "[warn] CA 安装未完成，将尝试直接拉取"
  elif ! registry_insecure_configured; then
    # HTTP：仅在实际需要拉取时才处理 insecure，避免离线/本地路径的多余告警
    if [[ -f /etc/docker/daemon.json ]] && grep -q "$REGISTRY" /etc/docker/daemon.json 2>/dev/null; then
      echo "[warn] daemon.json 已包含 $REGISTRY，但 docker info 未列出（可能未重启 Docker 或 JSON 非法）"
      echo "       修复：sudo systemctl restart docker；若失败：sudo bash fix-docker-insecure-registry.sh --registry $REGISTRY"
    fi
    if $ASSUME_YES; then
      configure_insecure_registry
    else
      echo "[warn] Docker 未将 $REGISTRY 列为 insecure-registries（HTTP registry 需要）；将先尝试直接拉取。"
    fi
  fi
fi
if ! $IMAGE_READY && ! docker pull "$AGENT_IMAGE"; then
  echo "[error] 拉取失败：$AGENT_IMAGE"
  if [[ "$REGISTRY_SCHEME" == "https" && ! $IMAGE_READY ]]; then
    # TLS 信任失败 → 回退 insecure-registries（测试/兼容场景）
    echo "[warn] HTTPS 信任拉取失败，回退 insecure-registries ..."
    if ! registry_insecure_configured; then
      $ASSUME_YES && configure_insecure_registry || true
    fi
    if ! docker pull "$AGENT_IMAGE"; then
      registry_preflight && tls_guidance || registry_unreachable_guidance
      exit 1
    fi
  elif ! registry_insecure_configured; then
    if $ASSUME_YES; then
      configure_insecure_registry
      docker pull "$AGENT_IMAGE" || { registry_preflight || { registry_unreachable_guidance; exit 1; }; insecure_guidance; exit 1; }
    else
      if registry_preflight; then insecure_guidance; else registry_unreachable_guidance; fi
      exit 1
    fi
  elif [[ -n "$MAAS_SRC_DIR" ]]; then
    echo "[info] 拉取失败，尝试从源码本地构建：$MAAS_SRC_DIR"
    if [[ -f "$MAAS_SRC_DIR/deploy/scripts/build-components.sh" ]]; then
      bash "$MAAS_SRC_DIR/deploy/scripts/build-components.sh" --role node-agent --tag "${AGENT_VERSION:-latest}" --registry "$REGISTRY" || true
      AGENT_IMAGE="maas/node-agent:${AGENT_VERSION:-latest}"
    elif [[ -f "$MAAS_SRC_DIR/build-components.sh" ]]; then
      bash "$MAAS_SRC_DIR/build-components.sh" --role node-agent --tag "${AGENT_VERSION:-latest}" || true
      AGENT_IMAGE="maas/node-agent:${AGENT_VERSION:-latest}"
    fi
    docker image inspect "$AGENT_IMAGE" >/dev/null 2>&1 || {
      echo "[error] 本地构建后仍未找到镜像 $AGENT_IMAGE"; exit 1; }
  else
    registry_preflight
    cat <<EOF

[error] 无法获取 node-agent 镜像：$AGENT_IMAGE
请任选其一：
  1) 节点本地构建（推荐；绕开 registry 网络问题）：
       MAAS_SRC_DIR=<repo> bash install-node-agent.sh ...
  2) 离线导入镜像包（脚本会加载并 retag，随后不再拉取）：
       docker save $AGENT_IMAGE | gzip > node-agent.tgz   # 管理机
       MAAS_IMAGE_TAR=node-agent.tgz bash install-node-agent.sh ...
  3) 管理面启用 registry 并推送（需计算节点可达该端口）：
       docker compose -f compose/management.yml --profile registry up -d
       bash deploy/scripts/build-components.sh --role node-agent --tag $AGENT_VERSION --registry $REGISTRY --push
  4) 使用可访问的私有 registry：MAAS_REGISTRY=<host:port>
EOF
    exit 1
  fi
fi

# ---------- registry 信任 & 容器出网预检 ----------
ensure_registry_trust
preflight_container_network || true

# ---------- 节点 ID ----------
machine_id=$(cat /etc/machine-id 2>/dev/null || hostname)
gpu_uuid=""
if command -v nvidia-smi >/dev/null 2>&1; then
  gpu_uuid=$(nvidia-smi --query-gpu=uuid --format=csv,noheader 2>/dev/null | head -1 || true)
elif [[ -r /sys/class/drm/card0/device/unique_id ]]; then
  gpu_uuid=$(tr -d '\0' < /sys/class/drm/card0/device/unique_id 2>/dev/null || true)
fi
NODE_ID="${MAAS_NODE_ID:-$(printf '%s' "${machine_id}${gpu_uuid}" | sha256sum | cut -c1-12)}"
echo "[2/4] 节点 ID=$NODE_ID（名称=$NODE_NAME）"

# ---------- GPU 设备参数 ----------
GPU_DEVICES=()
if [[ -e /dev/kfd || -e /dev/dri ]]; then
  [[ -e /dev/kfd ]] && GPU_DEVICES+=(--device=/dev/kfd)
  [[ -e /dev/dri ]] && GPU_DEVICES+=(--device=/dev/dri)
fi
GPU_GROUPS=()
if ! $IS_JETSON; then
  getent group video >/dev/null 2>&1 && GPU_GROUPS+=(--group-add video)
  getent group render >/dev/null 2>&1 && GPU_GROUPS+=(--group-add render)
fi

# ---------- 宿主信息（避免容器内探测不准） ----------
HOST_IP="$(hostname -I 2>/dev/null | awk '{print $1}')"
OS_NAME=""
if [[ -r /etc/os-release ]]; then
  OS_NAME="$(. /etc/os-release 2>/dev/null; printf '%s' "${PRETTY_NAME:-}")"
fi
CPU_CORES="$(nproc 2>/dev/null || echo '')"
CPU_MODEL="$(awk -F: '/model name/{print $2; exit} /Processor/{print $2; exit} /Hardware/{print $2; exit}' /proc/cpuinfo 2>/dev/null | sed 's/^ *//;s/ *$//')"
[[ -z "$CPU_MODEL" ]] && CPU_MODEL="$(uname -m)"
MEM_TOTAL_KB="$(awk '/MemTotal/{print $2}' /proc/meminfo 2>/dev/null || echo 0)"
MEM_AVAIL_KB="$(awk '/MemAvailable/{print $2}' /proc/meminfo 2>/dev/null || echo 0)"
DISK_TOTAL_B="$(df -B1 --output=size / 2>/dev/null | tail -1 | tr -d ' ' || echo 0)"
DISK_FREE_B="$(df -B1 --output=avail / 2>/dev/null | tail -1 | tr -d ' ' || echo 0)"

# ---------- 启动容器 ----------
echo "[3/4] 启动 node-agent"
docker rm -f maas-node-agent >/dev/null 2>&1 || true
RUNTIME_ARGS=()
if $IS_JETSON || docker info 2>/dev/null | sed -n '/Runtimes:/p' | grep -qi nvidia; then
  # Jetson 默认运行时为 nvidia，且不允许与 --gpus 同时使用
  RUNTIME_ARGS=(--runtime nvidia)
elif [[ "$VENDOR" == "nvidia" ]] && command -v nvidia-smi >/dev/null 2>&1; then
  RUNTIME_ARGS=(--gpus all)
fi
AGENT_IMAGE_DIGEST="$(docker inspect --format '{{index .RepoDigests 0}}' "$AGENT_IMAGE" 2>/dev/null || docker inspect --format '{{.Id}}' "$AGENT_IMAGE" 2>/dev/null || true)"
AGENT_CGROUP_PARENT="${MAAS_AGENT_CGROUP_PARENT:-}"
if [[ -n "$AGENT_CGROUP_PARENT" && ! -d "/sys/fs/cgroup/$AGENT_CGROUP_PARENT" ]]; then
  echo "[warn] cgroup parent $AGENT_CGROUP_PARENT 不存在，忽略 MAAS_AGENT_CGROUP_PARENT"
  AGENT_CGROUP_PARENT=""
fi
RUN_BASE=(docker run -d
  --name maas-node-agent
  --restart unless-stopped
  -e MAAS_HUB_URL="ws://${CONTROL_HOST}/ws/node-agent"
  -e MAAS_BOOTSTRAP_TOKEN="$BOOTSTRAP"
  -e MAAS_NODE_ID="$NODE_ID"
  -e MAAS_NODE_NAME="$NODE_NAME"
  -e MAAS_TENANT_ID="0"
  -e TZ="${MAAS_TZ:-${TZ:-Asia/Shanghai}}"
  -e MAAS_TZ="${MAAS_TZ:-${TZ:-Asia/Shanghai}}"
  -e MAAS_TRAINING_URL="${MAAS_TRAINING_URL:-http://${CONTROL_HOST%:*}:18083}"
  -e MAAS_INTERNAL_TOKEN="${MAAS_INTERNAL_TOKEN:-${INJECTED_INTERNAL_TOKEN:-}}"
  -e MAAS_VENDOR="$VENDOR"
  -e MAAS_JETSON="$IS_JETSON"
  -e MAAS_AGENT_IMAGE="$AGENT_IMAGE"
  -e MAAS_AGENT_IMAGE_DIGEST="$AGENT_IMAGE_DIGEST"
  -e MAAS_AGENT_VERSION="$AGENT_VERSION"
  -e MAAS_GPU_NAME="$GPU_NAME"
  -e MAAS_SYSFS_DRM_ROOT="/host-sys/class/drm"
  -e MAAS_IP_ADDRESS="$HOST_IP"
  -e MAAS_OS="$OS_NAME"
  -e MAAS_CPU_CORES="$CPU_CORES"
  -e MAAS_CPU_MODEL="$CPU_MODEL"
  -e MAAS_MEM_TOTAL_BYTES="$(( ${MEM_TOTAL_KB:-0} * 1024 ))"
  -e MAAS_MEM_FREE_BYTES="$(( ${MEM_AVAIL_KB:-0} * 1024 ))"
  -e MAAS_DISK_TOTAL_BYTES="$DISK_TOTAL_B"
  -e MAAS_DISK_FREE_BYTES="$DISK_FREE_B"
  -e MAAS_JOB_CGROUP_PARENT="${MAAS_JOB_CGROUP_PARENT:-}"
  -e MAAS_JOB_CPUSET_CPUS="${MAAS_JOB_CPUSET_CPUS:-}"
  -e MAAS_JOB_NO_SWAP="${MAAS_JOB_NO_SWAP:-true}"
  -e MAAS_JOB_CPU_SHARES="${MAAS_JOB_CPU_SHARES:-256}"
  -e MAAS_JOB_PIDS_LIMIT="${MAAS_JOB_PIDS_LIMIT:-2048}"
  -e MAAS_JOB_SHM_SIZE_BYTES="${MAAS_JOB_SHM_SIZE_BYTES:-2147483648}"
  -e MAAS_JOB_OOM_SCORE_ADJ="${MAAS_JOB_OOM_SCORE_ADJ:-500}"
  -e MAAS_JOB_INIT="${MAAS_JOB_INIT:-true}"
  -e MAAS_JOB_LOG_MAX_SIZE="${MAAS_JOB_LOG_MAX_SIZE:-50m}"
  -e MAAS_JOB_LOG_MAX_FILE="${MAAS_JOB_LOG_MAX_FILE:-3}"
  -e MAAS_BUILD_CGROUP_PARENT="${MAAS_BUILD_CGROUP_PARENT:-}"
  -v /var/run/docker.sock:/var/run/docker.sock
  -v /var/log/maas:/var/log/maas
  -v /etc/hostname:/host-etc/hostname:ro
  -v /etc/os-release:/host-etc/os-release:ro
  -v /sys:/host-sys:ro)
[[ -n "$AGENT_CGROUP_PARENT" ]] && RUN_BASE+=(--cgroup-parent "$AGENT_CGROUP_PARENT")
[[ -n "$NETWORK_MODE" ]] && RUN_BASE+=(--network "$NETWORK_MODE")
[[ -d /proc/device-tree ]] && RUN_BASE+=(-v /proc/device-tree:/host-proc-device-tree:ro)
run_try() {  # run_try <extra args...>
  docker rm -f maas-node-agent >/dev/null 2>&1 || true
  "${RUN_BASE[@]}" "$@" "$AGENT_IMAGE"
}
CID=""
if CID="$(run_try "${RUNTIME_ARGS[@]}" "${GPU_DEVICES[@]}" "${GPU_GROUPS[@]}" 2>/dev/null)" && [[ -n "$CID" ]]; then
  :
elif CID="$(run_try "${RUNTIME_ARGS[@]}" "${GPU_DEVICES[@]}" 2>/dev/null)" && [[ -n "$CID" ]]; then
  echo "[info] 忽略 group-add（宿主/Daemon 组不一致），已改用设备映射启动"
elif CID="$(run_try "${GPU_DEVICES[@]}" 2>/dev/null)" && [[ -n "$CID" ]]; then
  echo "[info] 未启用 GPU 运行时，已使用设备映射启动"
else
  echo "[error] 容器启动失败，详情："
  run_try "${RUNTIME_ARGS[@]}" "${GPU_DEVICES[@]}" "${GPU_GROUPS[@]}"
  exit 1
fi

sleep 3
if [[ "$(docker inspect -f '{{.State.Running}}' maas-node-agent 2>/dev/null)" == "true" ]]; then
  echo "[4/4] ✅ 接入成功"
  echo "      节点 ID   : $NODE_ID"
  echo "      节点名称  : $NODE_NAME"
  echo "      控制面    : $CONTROL_HOST"
  echo "      查看位置  : 基础设施 → 计算节点"
  exit 0
fi
echo "[error] node-agent 容器未运行，查看日志：docker logs -f maas-node-agent"
exit 1
