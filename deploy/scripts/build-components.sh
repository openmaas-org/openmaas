#!/usr/bin/env bash
# =============================================================
# build-components.sh —— 本地构建运行时组件镜像（可 push 到内置 registry）
# 用法：
#   bash build-components.sh --role all|model-ollama-worker,model-trainer --tag 0.1.0 \
#        [--base-vendor amd] [--registry 127.0.0.1:5000] [--push] [--export out.tar.gz]
#        [--platform <csv>] [--single]
# 默认多架构：MAAS_PLATFORMS（默认 linux/amd64,linux/arm64）；--platform 可任意扩展（含 mips 等）
#   - 多架构走 buildx，必须推送到 registry；无 registry 时自动回落单架构本地构建
#   - --single 仅本地单架构构建
# 说明：
#   - 组件镜像基于各 runtimes/*/Dockerfile，构建参数 BASE_IMAGE/OLLAMA_IMAGE 由硬件族决定
#   - --push 推送到 registry（多节点复用，方案 A）
#   - --export 导出离线包（方案 B：docker save | gzip）
# =============================================================
set -euo pipefail
cd "$(dirname "$0")/../.."

ROLES="all"; TAG="0.1.0"; VENDOR=""; REGISTRY=""; PUSH=false; EXPORT=""
PLATFORM="${MAAS_PLATFORMS:-linux/amd64,linux/arm64}"
SCHEME="${MAAS_REGISTRY_SCHEME:-http}"
CA_FILE="${MAAS_REGISTRY_CA_FILE:-deploy/docker-compose/registry/certs/ca.crt}"
APT_MIRROR="${MAAS_APT_MIRROR:-mirrors.aliyun.com}"
PIP_INDEX_URL="${MAAS_PIP_INDEX_URL:-https://mirrors.aliyun.com/pypi/simple/}"
REG_CACHE="${MAAS_BUILD_CACHE:-1}"   # 多架构时是否使用 registry 构建缓存（0=关闭）
BUILDER=""
LIST=false
SECURITY=false
AGENT_PLATFORM="${MAAS_AGENT_PLATFORMS:-}"   # node-agent 专用平台集（默认随 PLATFORM）
while [[ $# -gt 0 ]]; do
  case "$1" in
    --role) ROLES="$2"; shift 2;;
    --tag) TAG="$2"; shift 2;;
    --base-vendor) VENDOR="$2"; shift 2;;
    --registry) REGISTRY="$2"; shift 2;;
    --platform|--arch) PLATFORM="$2"; shift 2;;
    --list) LIST=true; shift;;
    --scheme) SCHEME="$2"; shift 2;;
    --no-registry-cache) REG_CACHE=0; shift;;
    --single) PLATFORM=""; shift;;
    --push) PUSH=true; shift;;
    --security) SECURITY=true; shift;;
    --export) EXPORT="$2"; shift 2;;
    *) echo "unknown arg: $1"; exit 1;;
  esac
done
if [[ -n "$PLATFORM" && -z "$REGISTRY" && "$LIST" != "true" ]]; then
  echo "[warn] 多架构（$PLATFORM）需 registry，未提供 --registry → 回落单架构本地构建（--single）"
  PLATFORM=""
fi
if [[ -n "$PLATFORM" ]]; then
  command -v docker >/dev/null 2>&1 || { echo "[error] 需要 docker buildx"; exit 1; }
  PUSH=true
  echo "[info] 多架构构建：$PLATFORM（buildx 推送；如失败请先：docker run --privileged --rm tonistiigi/binfmt --install all）"
fi

# TLS registry：安装 CA 到 docker CLI 并创建带 CA 的 buildx builder（多架构推送需 buildkit 信任）
ensure_registry_tls() {
  local host="$1" ca="$2" abs cfg
  if [[ ! -f "$ca" ]]; then
    echo "[warn] 未找到 CA 文件：$ca（用 MAAS_REGISTRY_CA_FILE 指定）；将以默认信任推送"
    return 0
  fi
  if command -v sudo >/dev/null 2>&1; then
    sudo mkdir -p "/etc/docker/certs.d/$host" 2>/dev/null && sudo cp "$ca" "/etc/docker/certs.d/$host/ca.crt" 2>/dev/null \
      && echo "[info] 已安装 CA 到 /etc/docker/certs.d/$host/ca.crt" \
      || echo "[warn] 未能写入 /etc/docker/certs.d（需 sudo）；docker CLI 推送/拉取可能失败"
  fi
  abs="$(cd "$(dirname "$ca")" && pwd)/$(basename "$ca")"
  cfg="$(mktemp)"
  printf '[registry."%s"]\n  ca = ["%s"]\n  insecure = false\n' "$host" "$abs" > "$cfg"
  docker buildx rm maas-tls >/dev/null 2>&1 || true
  docker buildx create --name maas-tls --driver docker-container \
    --driver-opt network=host --buildkitd-config "$cfg" >/dev/null
  rm -f "$cfg"
  docker buildx inspect --bootstrap maas-tls >/dev/null 2>&1 || true
  BUILDER="maas-tls"
  echo "[info] 使用 TLS buildx builder（maas-tls）"
}
if [[ -n "$REGISTRY" && "$SCHEME" == "https" ]]; then
  ensure_registry_tls "$REGISTRY" "$CA_FILE"
fi

[[ -z "$VENDOR" ]] && VENDOR=$(bash deploy/scripts/detect-env.sh --json | sed -n 's/.*"vendor":"\([a-z]*\)".*/\1/p')
case "$VENDOR" in
  nvidia) BASE_IMAGE="${BASE_IMAGE:-maas/flavor/nvidia:latest}";;
  amd)    BASE_IMAGE="${BASE_IMAGE:-maas/flavor/amd:latest}";;
  *)      BASE_IMAGE="${BASE_IMAGE:-maas/flavor/cpu:latest}";;
esac

# role → Dockerfile 目录映射
declare -A DIR=(
  [model-ollama-worker]=runtimes/model-ollama-worker
    [model-trainer]=runtimes/model-trainer
  [model-compressor]=runtimes/model-compressor
  [dataset-importer]=runtimes/dataset-importer
  [model-puller]=runtimes/model-puller
  [model-scanner]=runtimes/model-scanner
  [dataset-scanner]=runtimes/dataset-scanner
  [dataset-transformer]=runtimes/dataset-transformer
  [dataset-indexer]=runtimes/dataset-indexer
  [security-clamd]=deploy/clamav
  [model-provenance]=runtimes/provenance
  [node-agent]=runtimes/node-agent
  [image-builder]=runtimes/image-builder
  [image-scanner]=runtimes/scanner
  [model-inference-worker]=runtimes/inference-worker
  [imagegen-worker]=runtimes/imagegen-worker
)

build_one() {
  local role="$1" ctx="${DIR[$1]:-}"
  [[ -z "$ctx" ]] && { echo "[skip] unknown role=$role"; return; }
  # 可选 Dockerfile 覆盖（如 runtimes/image-builder/Dockerfile.security 安全叠加镜像）
  local dfile="${DFILE_OVERRIDE:-${ctx}/Dockerfile}"
  # model-provenance：优先快速 Dockerfile（基于已含 torch 的底座，避免从底层构建）；Dockerfile 作备用
  [[ "$role" == "model-provenance" && -f "${ctx}/Dockerfile.fast" ]] && dfile="${ctx}/Dockerfile.fast"
  # 安全叠加镜像：image-builder 基于已构建镜像叠加 trivy/syft/cosign
  if [[ "$SECURITY" == "true" && ("$role" == "image-builder" || "$role" == "image-scanner") ]]; then
    dfile="${ctx}/Dockerfile.security"
    [[ -z "$BASE_IMAGE" ]] && BASE_IMAGE="${REGISTRY:+${REGISTRY}/}maas/${role}:${TAG}"
  fi
  local role_tag="$TAG"
  # model-trainer：通用运行时镜像按「厂商-版本」打 tag（vendor ∈ nvidia/amd/huawei/intel/cpu）
  if [[ "$role" == "model-trainer" ]]; then
    local vtok="${VENDOR:-cpu}"
    case "$vtok" in
      rocm) vtok="amd" ;;
      asc*|huawei) vtok="huawei" ;;
      cuda|nvidia) vtok="nvidia" ;;
      xpu|intel) vtok="intel" ;;
    esac
    role_tag="${vtok}-${TAG}"
  fi
  local image="maas/${role}:${role_tag}"
  [[ -n "$REGISTRY" ]] && image="${REGISTRY}/maas/${role}:${role_tag}"
  local role_base="$BASE_IMAGE"
  # node-agent 默认用 python:3.12-slim，可用 NODE_AGENT_BASE_IMAGE 覆盖
  [[ "$role" == "node-agent" ]] && role_base="${NODE_AGENT_BASE_IMAGE:-python:3.12-slim}"
  # 多架构（buildx）时基础镜像需 registry 可达：自动补 registry 前缀
  if [[ -n "$PLATFORM" && -n "$REGISTRY" && "$role_base" == maas/flavor/* ]]; then
    role_base="${REGISTRY}/${role_base}"
  fi
  # 两阶段：确保运行时基础镜像存在（缺失则构建一次）
  if [[ "$role_base" == maas/flavor/* ]]; then
    docker image inspect "$role_base" >/dev/null 2>&1 || {
      echo "[build] 基础镜像缺失，先构建：$role_base"
      bash deploy/scripts/build-base.sh --vendor "${VENDOR:-cpu}" || true
    }
  fi
  local role_platform="$PLATFORM"
  [[ "$role" == "node-agent" && -n "$AGENT_PLATFORM" ]] && role_platform="$AGENT_PLATFORM"
  echo "[build] role=$role image=$image${role_platform:+ platform=$role_platform} base=$role_base"
  if [[ -n "$role_platform" ]]; then
    # 多架构：buildx 直接推送（无法 --load）；可选 registry 构建缓存复用层
    local cache_args=()
    if [[ -n "$REGISTRY" && "$REG_CACHE" != "0" ]]; then
      cache_args=(--cache-from "type=registry,ref=${REGISTRY}/maas/cache/${role}:buildcache"
                  --cache-to "type=registry,ref=${REGISTRY}/maas/cache/${role}:buildcache,mode=max")
      echo "[build] registry cache: ${REGISTRY}/maas/cache/${role}:buildcache"
    fi
    docker buildx build ${BUILDER:+--builder "$BUILDER"} --platform "$role_platform" \
      "${cache_args[@]}" \
      -f "$dfile" \
      --build-arg BASE_IMAGE="$role_base" \
      --build-arg APT_MIRROR="$APT_MIRROR" \
      --build-arg PIP_INDEX_URL="$PIP_INDEX_URL" \
      --build-arg OLLAMA_IMAGE="${OLLAMA_IMAGE:-ollama/ollama:latest}" \
      --build-arg MAAS_AGENT_VERSION="$TAG" \
      -t "$image" --push . || { echo "[error] buildx build 失败（需 docker buildx）"; exit 1; }
  else
    docker build -f "$dfile" \
      --build-arg BASE_IMAGE="$role_base" \
      --build-arg APT_MIRROR="$APT_MIRROR" \
      --build-arg PIP_INDEX_URL="$PIP_INDEX_URL" \
      --build-arg OLLAMA_IMAGE="${OLLAMA_IMAGE:-ollama/ollama:latest}" \
      --build-arg MAAS_AGENT_VERSION="$TAG" \
      -t "$image" .
    if $PUSH && [[ -n "$REGISTRY" ]]; then
      docker push "$image"
    fi
  fi
  if [[ -n "$EXPORT" ]]; then
    echo "$image" >> /tmp/maas-images.txt
  fi
}

if $LIST; then
  echo "组件角色与目录："
  for k in "${!DIR[@]}"; do echo "  - $k -> ${DIR[$k]}"; done | sort
  echo "默认平台集：$PLATFORM（node-agent 可用 MAAS_AGENT_PLATFORMS 覆盖）"
  exit 0
fi

IMAGES=()
if [[ "$ROLES" == "all" ]]; then
  IMAGES=(model-ollama-worker model-trainer model-compressor dataset-importer model-puller image-scanner node-agent image-builder model-inference-worker imagegen-worker)
else
  IFS=',' read -ra IMAGES <<< "$ROLES"
fi
: > /tmp/maas-images.txt
for r in "${IMAGES[@]}"; do build_one "$r"; done

if [[ -n "$EXPORT" ]]; then
  echo "[export] -> $EXPORT"
  docker save $(cat /tmp/maas-images.txt) | gzip > "$EXPORT"
fi
echo "[build-components] done"
