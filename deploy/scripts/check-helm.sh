#!/usr/bin/env bash
# Helm 骨架校验：lint + template 可渲染。未安装 helm 时跳过（不阻断本地）。
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
CHART="$ROOT/deploy/helm/maas"
if ! command -v helm >/dev/null 2>&1; then
  echo "[check-helm] helm 未安装，跳过"
  exit 0
fi
SECRETS=(
  --set secrets.dbPassword=check-only
  --set secrets.minioSecretKey=check-only
  --set secrets.jwtSecret=check-only
  --set secrets.maasSecretKey=check-only
  --set secrets.bootstrapToken=check-only
  --set secrets.adminInitialPassword=Admin@12345
)
helm lint "$CHART" "${SECRETS[@]}"
helm template maas "$CHART" -n maas "${SECRETS[@]}" >/tmp/maas-helm-render.yaml
python3 - <<'PY'
import yaml
docs = [d for d in yaml.safe_load_all(open('/tmp/maas-helm-render.yaml')) if d]
if not docs:
    raise SystemExit('helm render empty')
print(f'[check-helm] rendered objects={len(docs)}')
PY
helm template maas "$CHART" -n maas "${SECRETS[@]}" \
  --set runtime.enabled=true \
  --set runtime.workloads.model-puller.enabled=true \
  --set runtime.workloads.model-inference-worker.enabled=true \
  --set runtime.workloads.imagegen-worker.enabled=true \
  --set ingress.enabled=true >/tmp/maas-helm-runtime.yaml
python3 - <<'PY'
import yaml
docs = [d for d in yaml.safe_load_all(open('/tmp/maas-helm-runtime.yaml')) if d]
print(f'[check-helm] runtime render objects={len(docs)}')
PY
echo "[check-helm] OK"
