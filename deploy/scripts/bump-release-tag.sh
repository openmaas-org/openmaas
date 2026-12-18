#!/usr/bin/env bash
# 递增发布小版本（patch +1，大版本/中版本不变；上限 9999）。
# 同步更新 deploy/docker-compose/.env 的 MAAS_RELEASE_TAG 与 deploy/images/components.yaml 的 defaultTag。
# 用法：bash deploy/scripts/bump-release-tag.sh [--print]
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
ENV="$ROOT/deploy/docker-compose/.env"
COMPONENTS="$ROOT/deploy/images/components.yaml"

cur="$(grep -E '^MAAS_RELEASE_TAG=' "$ENV" | head -1 | cut -d= -f2- || true)"
cur="${cur:-0.2.1}"
IFS='.' read -r major minor patch <<< "$cur"
major="${major:-0}"; minor="${minor:-0}"; patch="${patch:-0}"
next=$((patch + 1))
if [[ "$next" -gt 9999 ]]; then
  echo "[bump] patch 已达上限 9999，请手动提升 minor" >&2; exit 1
fi
new="${major}.${minor}.${next}"

if [[ "${1:-}" == "--print" ]]; then echo "$new"; exit 0; fi

sed -i -E "s/^MAAS_RELEASE_TAG=.*/MAAS_RELEASE_TAG=${new}/" "$ENV"
sed -i -E "s/defaultTag: \"[^\"]*\"/defaultTag: \"${new}\"/" "$COMPONENTS"
echo "[bump] ${cur} -> ${new}（已更新 .env 与 components.yaml）" >&2
echo "${new}"
