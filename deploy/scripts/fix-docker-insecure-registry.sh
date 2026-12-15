#!/usr/bin/env bash
# =============================================================
# fix-docker-insecure-registry.sh —— 安全写入 Docker insecure-registries
# 可在 Docker 已宕机时运行；备份、JSON 校验、重启失败自动回滚。
# 用法：
#   sudo bash fix-docker-insecure-registry.sh --registry registry.example.com:15000
#   选项：--registry <host:port>（可多次）、--file <path>、--no-restart、--dry-run
# =============================================================
set -euo pipefail

DAEMON="/etc/docker/daemon.json"
REGISTRIES=()
NO_RESTART=false
DRY_RUN=false

while [[ $# -gt 0 ]]; do
  case "$1" in
    --registry) REGISTRIES+=("$2"); shift 2;;
    --file) DAEMON="$2"; shift 2;;
    --no-restart) NO_RESTART=true; shift;;
    --dry-run) DRY_RUN=true; shift;;
    *) echo "unknown arg: $1"; exit 1;;
  esac
done

[[ ${#REGISTRIES[@]} -gt 0 ]] || { echo "[error] 需要 --registry <host:port>（可多次）"; exit 1; }

# 合并 JSON（保留既有键；非法则丢弃并重建，备份由调用方处理）
merge_json() {  # merge_json <in|-|> <regs...>
  local infile="$1"; shift
  python3 - "$infile" "$@" <<'PY'
import json, sys
infile = sys.argv[1]
regs = sys.argv[2:]
data = {}
if infile and infile != "-":
    try:
        with open(infile) as f:
            loaded = json.load(f)
        if isinstance(loaded, dict):
            data = loaded
    except FileNotFoundError:
        data = {}
    except Exception:
        sys.stderr.write("[warn] 现有 daemon.json 非法，将重建\n")
        data = {}
lst = data.get("insecure-registries")
if not isinstance(lst, list):
    lst = []
for r in regs:
    if r and r not in lst:
        lst.append(r)
data["insecure-registries"] = lst
print(json.dumps(data, indent=2, ensure_ascii=False))
PY
}

TS="$(date +%s)"
CUR=""
if [[ -f "$DAEMON" ]]; then
  CUR="$(mktemp)"
  cat "$DAEMON" > "$CUR" 2>/dev/null || true
fi

if ! OUT="$(merge_json "${CUR:--}" "${REGISTRIES[@]}")"; then
  echo "[error] 合并 daemon.json 失败"; exit 1
fi
if ! printf '%s' "$OUT" | python3 -m json.tool >/dev/null 2>&1; then
  echo "[error] 生成的 daemon.json 非法"; exit 1
fi

if $DRY_RUN; then
  echo "[dry-run] 将写入 $DAEMON："
  printf '%s\n' "$OUT"
  exit 0
fi

# 备份（非法文件另存 .invalid）
if [[ -f "$DAEMON" ]]; then
  if python3 -m json.tool "$DAEMON" >/dev/null 2>&1; then
    cp "$DAEMON" "$DAEMON.bak.$TS"; echo "[backup] $DAEMON.bak.$TS"
  else
    cp "$DAEMON" "$DAEMON.invalid.$TS"; echo "[backup] 非法文件已备份为 $DAEMON.invalid.$TS"
  fi
fi

mkdir -p "$(dirname "$DAEMON")"
printf '%s\n' "$OUT" > "$DAEMON"
echo "[write] 已写入 $DAEMON：insecure-registries = ${REGISTRIES[*]}"

if $NO_RESTART; then
  echo "[info] 已跳过重启；请手动执行：sudo systemctl restart docker"
  exit 0
fi

restart_docker() { systemctl restart docker 2>/dev/null || service docker restart 2>/dev/null; }
if ! restart_docker; then
  echo "[error] Docker 重启失败，回滚配置..."
  if [[ -f "$DAEMON.bak.$TS" ]]; then cp "$DAEMON.bak.$TS" "$DAEMON"; else rm -f "$DAEMON"; fi
  restart_docker || true
  echo "[error] 已回滚。请检查配置与日志：journalctl -xeu docker"
  exit 1
fi
echo "[ok] Docker 已重启并信任：${REGISTRIES[*]}"
