#!/usr/bin/env bash
# =============================================================
# gen-registry-cert.sh —— 生成内置 registry（zot）TLS 用的内部 CA 与服务器证书
#
# 用法：
#   bash deploy/scripts/gen-registry-cert.sh [--host <IP或DNS>] [--sans "a,b"] [--out <dir>] [--days 3650]
#
# 说明：
#   - 生成 CA（ca.key/ca.crt，10 年）与服务器证书（server.key/server.crt，SAN 覆盖 host/localhost/127.0.0.1/容器名）；
#   - 默认 host 取 MAAS_REGISTRY_HOST，其次取本机主 IP，最后 127.0.0.1；
#   - 证书仅用于内网私有化部署；生产建议换成受信 CA（或 HTTPS 域名 + 公信证书）。
# =============================================================
set -euo pipefail
cd "$(dirname "$0")/../.."

HOST="${MAAS_REGISTRY_HOST:-}"
OUT="deploy/docker-compose/registry/certs"
DAYS=3650
EXTRA_SANS="${MAAS_REGISTRY_SANS:-}"

while [[ $# -gt 0 ]]; do
  case "$1" in
    --host) HOST="$2"; shift 2;;
    --sans) EXTRA_SANS="$2"; shift 2;;
    --out) OUT="$2"; shift 2;;
    --days) DAYS="$2"; shift 2;;
    -h|--help) sed -n '2,14p' "$0"; exit 0;;
    *) echo "unknown arg: $1"; exit 1;;
  esac
done

if [[ -z "$HOST" ]]; then
  HOST="$(hostname -I 2>/dev/null | awk '{print $1}')"
  HOST="${HOST:-127.0.0.1}"
fi
# 去掉可能的协议/端口，仅保留主机部分
HOST_ONLY="${HOST#*://}"; HOST_ONLY="${HOST_ONLY%%:*}"
PORT_ONLY=""; [[ "$HOST" == *:* && "$HOST" != *"://"* ]] && PORT_ONLY="${HOST##*:}"

command -v openssl >/dev/null 2>&1 || { echo "[error] 需要 openssl"; exit 1; }
mkdir -p "$OUT"
cd "$OUT"

san_of() {
  local v="$1"
  if [[ "$v" =~ ^[0-9]+(\.[0-9]+){3}$ || "$v" == *:* ]]; then echo "IP:$v"; else echo "DNS:$v"; fi
}

SANS="DNS:localhost,IP:127.0.0.1,$(san_of "$HOST_ONLY"),DNS:zot,DNS:maas-registry"
if [[ -n "$EXTRA_SANS" ]]; then
  IFS=',' read -ra _extra <<< "$EXTRA_SANS"
  for e in "${_extra[@]}"; do [[ -n "$e" ]] && SANS="$SANS,$(san_of "$e")"; done
fi

echo "[gen] 生成内部 CA..."
openssl genrsa -out ca.key 4096 >/dev/null 2>&1
openssl req -x509 -new -nodes -key ca.key -sha256 -days "$DAYS" \
  -subj "/CN=MAAS Internal Registry CA" \
  -addext "basicConstraints=critical,CA:TRUE" \
  -addext "keyUsage=critical,keyCertSign,cRLSign" \
  -out ca.crt >/dev/null 2>&1

echo "[gen] 生成服务器证书（SAN: $SANS）..."
openssl genrsa -out server.key 4096 >/dev/null 2>&1
openssl req -new -key server.key -subj "/CN=$HOST_ONLY" -out server.csr >/dev/null 2>&1
cat > server.ext <<EOF
basicConstraints=CA:FALSE
keyUsage=critical,digitalSignature,keyEncipherment
extendedKeyUsage=serverAuth
subjectAltName=$SANS
EOF
openssl x509 -req -in server.csr -CA ca.crt -CAkey ca.key -CAcreateserial \
  -out server.crt -days "$DAYS" -sha256 -extfile server.ext >/dev/null 2>&1
rm -f server.csr server.ext ca.srl

chmod 600 ca.key server.key 2>/dev/null || true
chmod 644 ca.crt server.crt 2>/dev/null || true

echo "[gen] 完成：$OUT/{ca.crt,ca.key,server.crt,server.key}"
echo ""
echo "启用 TLS（管理面）："
echo "  1) 设置 MAAS_REGISTRY_SCHEME=https"
echo "  2) 设置 MAAS_ZOT_CONFIG=../registry/zot-config-tls.json"
echo "  3) 确认 compose 已挂载 $OUT -> /etc/zot/certs"
echo "  4) 重启：docker compose -f compose/management.yml --profile registry up -d"
echo ""
echo "节点侧：一键接入脚本会自动下载并信任 ca.crt（Windows 导入受信任根，Linux 写入 certs.d/系统 CA）。"
echo "控制面自身：build-components.sh 在 https 模式下会自动安装 CA 到 /etc/docker/certs.d 与系统信任。"
echo "校验：curl --cacert $OUT/ca.crt https://$HOST_ONLY${PORT_ONLY:+:$PORT_ONLY}/v2/"
