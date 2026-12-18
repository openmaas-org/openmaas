#!/usr/bin/env bash
# =============================================================
# preflight-env.sh —— OpenMaas Quickstart 启动前环境预检
# 用法：
#   bash deploy/scripts/preflight-env.sh
#   bash deploy/scripts/preflight-env.sh --strict   # 告警也视为失败（适合全新机器/CI）
# 说明：
#   - 只读检查，不自动安装或修改系统配置
#   - 检查 Git、Docker、Compose v2、Docker daemon、CPU/内存/磁盘与默认端口
#   - 可通过 MAAS_PREFLIGHT_MIN_DISK_GB / MIN_MEM_GB / MIN_CPU 覆盖阈值
#   - 可通过 MAAS_PREFLIGHT_SKIP_PORTS=1 跳过端口占用检查
# =============================================================
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
P0_DOC="docs/ref/deployment-faq/00-prerequisites.md"
STRICT=false
SKIP_PORTS="${MAAS_PREFLIGHT_SKIP_PORTS:-0}"
MIN_DISK_GB="${MAAS_PREFLIGHT_MIN_DISK_GB:-20}"
MIN_MEM_GB="${MAAS_PREFLIGHT_MIN_MEM_GB:-16}"
MIN_CPU="${MAAS_PREFLIGHT_MIN_CPU:-4}"
PORTS="${MAAS_PREFLIGHT_PORTS:-5173 18080 19000 19001 15432 16379 18848 19849}"

while [[ $# -gt 0 ]]; do
  case "$1" in
    --strict) STRICT=true; shift;;
    -h|--help)
      echo "用法：bash deploy/scripts/preflight-env.sh [--strict]"
      echo "环境变量：MAAS_PREFLIGHT_MIN_DISK_GB=${MIN_DISK_GB} MAAS_PREFLIGHT_MIN_MEM_GB=${MIN_MEM_GB} MAAS_PREFLIGHT_MIN_CPU=${MIN_CPU} MAAS_PREFLIGHT_SKIP_PORTS=${SKIP_PORTS}"
      exit 0;;
    *) echo "[error] unknown arg: $1" >&2; exit 2;;
  esac
done

for value in "$MIN_DISK_GB" "$MIN_MEM_GB" "$MIN_CPU"; do
  [[ "$value" =~ ^[0-9]+$ ]] || { echo "[error] 预检阈值必须是非负整数：$value" >&2; exit 2; }
done

FAIL=0
WARN=0

note() { echo "[preflight] $*"; }
info() { echo "[ INFO ] $*"; }
ok() { echo "[  OK  ] $*"; }
warn_msg() { echo "[ WARN ] $*" >&2; WARN=$((WARN + 1)); }
fail_msg() { echo "[ FAIL ] $*" >&2; FAIL=$((FAIL + 1)); }

port_in_use() {
  local port="$1"
  if command -v ss >/dev/null 2>&1; then
    if ss -lnt 2>/dev/null | awk '{print $4}' | grep -Eq "[:.]${port}$"; then
      return 0
    fi
  fi
  if command -v lsof >/dev/null 2>&1; then
    if lsof -nP -iTCP:"$port" -sTCP:LISTEN >/dev/null 2>&1; then
      return 0
    fi
  fi
  if command -v netstat >/dev/null 2>&1; then
    if netstat -lnt 2>/dev/null | awk '{print $4}' | grep -Eq "[:.]${port}$"; then
      return 0
    fi
  fi
  return 1
}

OS="$(uname -s 2>/dev/null || echo unknown)"
ARCH="$(uname -m 2>/dev/null || echo unknown)"
WSL=false
if [[ -r /proc/version ]] && grep -qi microsoft /proc/version 2>/dev/null; then
  WSL=true
fi
note "环境预检开始：os=${OS} arch=${ARCH} wsl=${WSL} user=$(id -un 2>/dev/null || echo unknown)"
case "$OS" in
  Linux|Darwin) ;;
  *) warn_msg "未识别的操作系统 ${OS}；推荐 Ubuntu 22.04/24.04 或 Windows + WSL2（见 ${P0_DOC}）" ;;
esac
case "$ARCH" in
  x86_64|amd64|arm64|aarch64) ;;
  *) warn_msg "CPU 架构 ${ARCH} 未在主要验证范围；推荐 x86_64（见 ${P0_DOC}）" ;;
esac

if command -v git >/dev/null 2>&1; then
  ok "git 可用：$(git --version 2>/dev/null | head -1)"
else
  warn_msg "未找到 git：如需 clone 代码请先安装（Ubuntu: sudo apt update && sudo apt install -y git）；参考 ${P0_DOC}"
fi

DOCKER_AVAILABLE=false
if ! command -v docker >/dev/null 2>&1; then
  fail_msg "未找到 docker：请安装 Docker Engine 或 Docker Desktop，并确认已加入 PATH；参考 ${P0_DOC}"
else
  DOCKER_AVAILABLE=true
  DOCKER_VERSION="$(docker --version 2>/dev/null | head -1 || true)"
  if [[ -n "$DOCKER_VERSION" ]]; then
    ok "Docker CLI 可用：${DOCKER_VERSION}"
  else
    ok "Docker CLI 可用"
  fi
  if [[ "$DOCKER_VERSION" =~ Docker\ version\ ([0-9]+)\. ]]; then
    DOCKER_MAJOR="${BASH_REMATCH[1]}"
    if (( DOCKER_MAJOR < 24 )); then
      warn_msg "Docker 版本 ${DOCKER_MAJOR} 低于 24；建议升级 Docker 24+"
    fi
  fi
fi

if $DOCKER_AVAILABLE; then
  if docker compose version >/dev/null 2>&1; then
    COMPOSE_VERSION="$(docker compose version --short 2>/dev/null || docker compose version 2>/dev/null | head -1 || true)"
    ok "Docker Compose v2 可用：${COMPOSE_VERSION:-docker compose}"
  else
    fail_msg "Docker Compose v2 不可用：需要 'docker compose'（不是旧版 'docker-compose'）；Linux 请安装 docker-compose-plugin；参考 ${P0_DOC}"
  fi
fi

if $DOCKER_AVAILABLE; then
  if docker info >/dev/null 2>&1; then
    ok "Docker daemon 可用"
  else
    fail_msg "Docker daemon 不可用或权限不足：Linux 请启动 docker 服务；Windows/macOS 请启动 Docker Desktop；若提示 permission denied，执行 sudo usermod -aG docker \"\$USER\" 后重新打开终端；参考 ${P0_DOC}"
  fi
fi

CPU="$(nproc 2>/dev/null || sysctl -n hw.ncpu 2>/dev/null || true)"
CPU="${CPU:-0}"
if [[ "$CPU" =~ ^[0-9]+$ ]] && (( CPU > 0 )); then
  info "CPU: ${CPU} 核（建议 ${MIN_CPU}+）"
  if (( CPU < MIN_CPU )); then
    warn_msg "CPU ${CPU} 核低于建议值 ${MIN_CPU}；可先使用最小构建验证（见 QUICKSTART）"
  else
    ok "CPU 满足建议基线"
  fi
else
  warn_msg "无法检测 CPU 核心数"
fi

MEM_GIB=""
if [[ -r /proc/meminfo ]]; then
  MEM_GIB="$(awk '/MemTotal/{printf "%d", $2/1024/1024}' /proc/meminfo 2>/dev/null || true)"
elif [[ "$OS" == "Darwin" ]]; then
  MEM_BYTES="$(sysctl -n hw.memsize 2>/dev/null || true)"
  if [[ "$MEM_BYTES" =~ ^[0-9]+$ ]]; then
    MEM_GIB=$(( MEM_BYTES / 1024 / 1024 / 1024 ))
  fi
fi
if [[ "$MEM_GIB" =~ ^[0-9]+$ ]] && (( MEM_GIB > 0 )); then
  info "内存: ${MEM_GIB} GiB（建议 ${MIN_MEM_GB}+）"
  if (( MEM_GIB < MIN_MEM_GB )); then
    warn_msg "内存 ${MEM_GIB} GiB 低于建议值 ${MIN_MEM_GB} GiB；低内存机器请先看 QUICKSTART 的最小构建验证"
  else
    ok "内存满足建议基线"
  fi
else
  warn_msg "无法检测内存大小"
fi

DISK_GIB="$(df -Pk "$ROOT" 2>/dev/null | awk 'NR==2 {print int($4/1024/1024)}' || true)"
if [[ "$DISK_GIB" =~ ^[0-9]+$ ]] && (( DISK_GIB > 0 )); then
  info "可用磁盘: ${DISK_GIB} GiB（建议 ${MIN_DISK_GB}+）"
  if (( DISK_GIB < MIN_DISK_GB )); then
    warn_msg "可用磁盘 ${DISK_GIB} GiB 低于建议值 ${MIN_DISK_GB} GiB；首次构建/镜像缓存可能占满磁盘（见 ${P0_DOC}）"
  else
    ok "磁盘满足建议基线"
  fi
else
  warn_msg "无法检测可用磁盘空间"
fi

if [[ -d "$ROOT/deploy/docker-compose" && ! -w "$ROOT/deploy/docker-compose" ]]; then
  fail_msg "当前用户无法写入 $ROOT/deploy/docker-compose：请检查目录权限，不要使用 sudo 运行 quickstart"
fi
if [[ "$(id -u 2>/dev/null || echo 1)" == "0" ]]; then
  warn_msg "当前以 root 身份运行：生成的 docker_data 可能归属 root；建议使用普通用户 + docker 组运行"
fi

if [[ "$SKIP_PORTS" == "1" ]]; then
  info "已跳过端口占用检查（MAAS_PREFLIGHT_SKIP_PORTS=1）"
elif ! command -v ss >/dev/null 2>&1 && ! command -v lsof >/dev/null 2>&1 && ! command -v netstat >/dev/null 2>&1; then
  warn_msg "未找到 ss / lsof / netstat，跳过端口占用检查"
else
  BUSY_PORTS=()
  for port in $PORTS; do
    if port_in_use "$port"; then
      BUSY_PORTS+=("$port")
    fi
  done
  if (( ${#BUSY_PORTS[@]} > 0 )); then
    warn_msg "以下默认端口已被占用：${BUSY_PORTS[*]}（若为已运行的 OpenMaas 栈可忽略；首次部署请释放端口或修改映射，见 docs/ref/deployment-faq/04-config-startup.md）"
  else
    ok "默认端口空闲：${PORTS}"
  fi
fi

if (( FAIL > 0 )); then
  echo "[preflight-env] FAILED fail=${FAIL} warnings=${WARN}（请修复后重试；参考 ${P0_DOC}）" >&2
  exit 1
fi
if (( WARN > 0 )); then
  if $STRICT; then
    echo "[preflight-env] FAILED (strict) warnings=${WARN}（--strict 模式下告警视为失败）" >&2
    exit 1
  fi
  echo "[preflight-env] PASSED warnings=${WARN}（如需跳过 quickstart 预检可使用 --skip-preflight）"
  exit 0
fi
echo "[preflight-env] OK"
