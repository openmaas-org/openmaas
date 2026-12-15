#!/usr/bin/env bash
# 递增 Java 管理面服务统一部署版本（patch +1）。
# 同步更新 deploy/docker-compose/.env 的 MAAS_SERVICE_TAG 与 Helm values 的 global.serviceImageTag。
# 用法：bash deploy/scripts/bump-service-tag.sh [--print]
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
ENV="$ROOT/deploy/docker-compose/.env"
VALUES="$ROOT/deploy/helm/maas/values.yaml"

cur="$(grep -E '^MAAS_SERVICE_TAG=' "$ENV" 2>/dev/null | head -1 | cut -d= -f2- || true)"
cur="${cur:-0.1.0}"
IFS='.' read -r major minor patch <<< "$cur"
major="${major:-0}"; minor="${minor:-0}"; patch="${patch:-0}"
next=$((patch + 1))
if [[ "$next" -gt 9999 ]]; then
  echo "[bump-service] patch 已达上限 9999，请手动提升 minor" >&2; exit 1
fi
new="${major}.${minor}.${next}"
if [[ "${1:-}" == "--print" ]]; then echo "$new"; exit 0; fi
sed -i -E "s/^MAAS_SERVICE_TAG=.*/MAAS_SERVICE_TAG=${new}/" "$ENV"
sed -i -E "s/^MAAS_SERVICE_TAG=.*/MAAS_SERVICE_TAG=${new}/" "$ROOT/deploy/docker-compose/.env.example"
sed -i -E "s/^  serviceImageTag: \"[^\"]*\"/  serviceImageTag: \"${new}\"/" "$VALUES"
CHART="$ROOT/deploy/helm/maas/Chart.yaml"
if [[ -f "$CHART" ]]; then
  sed -i -E "s/^version: .*/version: ${new}/" "$CHART"
  sed -i -E "s/^appVersion: .*/appVersion: \"${new}\"/" "$CHART"
fi
echo "[bump-service] ${cur} -> ${new}（已更新 .env 与 Helm values）" >&2
echo "${new}"
