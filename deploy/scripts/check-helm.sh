#!/usr/bin/env bash
# Helm 骨架校验：lint + template 可渲染。
# 未安装 helm 时由 ensure-helm.sh 自动下载到本地缓存，避免每次环境准备成为障碍。
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
CHART="$ROOT/deploy/helm/maas"
HELM="$(bash "$ROOT/deploy/scripts/ensure-helm.sh")"
echo "[check-helm] helm=$("$HELM" version --short 2>/dev/null || echo "$HELM")"
SECRETS=(
  --set secrets.dbPassword=check-only
  --set secrets.minioSecretKey=check-only
  --set secrets.jwtSecret=check-only
  --set secrets.maasSecretKey=check-only
  --set secrets.bootstrapToken=check-only
  --set secrets.adminInitialPassword=Admin@12345
)
"$HELM" lint "$CHART" "${SECRETS[@]}"
"$HELM" template maas "$CHART" -n maas "${SECRETS[@]}" >/tmp/maas-helm-render.yaml
python3 - <<'PY'
import yaml
docs = [d for d in yaml.safe_load_all(open('/tmp/maas-helm-render.yaml')) if d]
if not docs:
    raise SystemExit('helm render empty')
print(f'[check-helm] rendered objects={len(docs)}')
PY
"$HELM" template maas "$CHART" -n maas "${SECRETS[@]}" \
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
