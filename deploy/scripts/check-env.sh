#!/usr/bin/env bash
# 环境变量审计：关键变量必须存在于 .env.example 且必填项非空；列出 compose 引用但样例缺失的变量。
# 用法：bash deploy/scripts/check-env.sh
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
EXAMPLE="$ROOT/deploy/docker-compose/.env.example"
COMPOSE_DIR="$ROOT/deploy/docker-compose/compose"

# 必须出现在样例中
REQUIRED=(MAAS_HOST_IP MAAS_PUBLIC_PORT MAAS_REGISTRY_PORT MAAS_SECRET_KEY ADMIN_INITIAL_PASSWORD MAAS_ASSISTANT_SECRET MAAS_ADMIN_SECRET MAAS_INSTALL_SCRIPT_BASE MAAS_RESOURCE_PROFILE MAAS_TRAINING_ADMISSION_CONTROL_CPU MAAS_TRAINING_ADMISSION_DISK_MIN_FREE_MIB)
# 必须非空
NON_EMPTY=(MAAS_HOST_IP)

fail=0
for k in "${REQUIRED[@]}"; do
  if ! grep -qE "^${k}=" "$EXAMPLE"; then echo "[FAIL] .env.example 缺少 $k"; fail=1; fi
done
for k in "${NON_EMPTY[@]}"; do
  v="$(grep -E "^${k}=" "$EXAMPLE" | head -1 | cut -d= -f2- || true)"
  if [[ -z "$v" ]]; then echo "[FAIL] $k 必须非空（共享根变量）"; fail=1; fi
done

# compose 引用 vs 样例（仅告警）
python3 - "$COMPOSE_DIR" "$EXAMPLE" <<'PY'
import re, sys, pathlib
compose=""
for f in pathlib.Path(sys.argv[1]).glob("*.yml"):
    compose += f.read_text(encoding="utf-8")
example = pathlib.Path(sys.argv[2]).read_text(encoding="utf-8")
vars_ = set(re.findall(r'\$\{([A-Z0-9_]+)', compose))
envvars = set(re.findall(r'^([A-Z0-9_]+)=', example, re.M))
missing = sorted(v for v in vars_ if v not in envvars)
if missing:
    print(f"[warn] compose 引用但 .env.example 未列出的变量（{len(missing)}，多为内部/可选）：")
    print("  " + ", ".join(missing))
PY

# 运行时一致性（可选）：MinIO 容器 root 口令需与 .env 的 MINIO_SECRET_KEY 一致
if command -v docker >/dev/null 2>&1; then
  if docker inspect minio >/dev/null 2>&1; then
    root_pw="$(docker inspect minio --format '{{range .Config.Env}}{{println .}}{{end}}' | grep -E '^MINIO_ROOT_PASSWORD=' | cut -d= -f2- || true)"
    env_pw="$(grep -E '^MINIO_SECRET_KEY=' "$ROOT/deploy/docker-compose/.env" | head -1 | cut -d= -f2- || true)"
    if [[ -n "$root_pw" && -n "$env_pw" && "$root_pw" != "$env_pw" ]]; then
      echo "[FAIL] MinIO 容器 MINIO_ROOT_PASSWORD 与 .env MINIO_SECRET_KEY 不一致（组件将 SignatureDoesNotMatch）"
      fail=1
    fi
  fi
fi

if [[ "$fail" = "1" ]]; then echo "[check-env] FAILED"; exit 1; fi
echo "[check-env] OK"
