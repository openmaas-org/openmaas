#!/usr/bin/env bash
# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0
#
# 本地 Docker 镜像 GC（P0.4）。
#
# 默认 dry-run；只删除满足以下全部条件的 tag：
#   - repository 匹配 --repository-prefix（默认 maas/）
#   - 超过 --retention-days
#   - 不在每个 repository 最近 --keep-per-repo 个 tag 内
#   - 未被任何容器（running/stopped）使用
#   - 未被 trainers.yaml / spec-templates / .env 当前配置引用
#
# 不删除 volume，不清理 BuildKit 缓存；BuildKit GC 由 buildkitd 配置负责。
#
# 用法：
#   bash deploy/scripts/gc-docker-images.sh                 # dry-run
#   bash deploy/scripts/gc-docker-images.sh --apply         # 执行
#   bash deploy/scripts/gc-docker-images.sh --retention-days 30 --keep-per-repo 3

set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
APPLY=false
RETENTION_DAYS=30
KEEP_PER_REPO=3
REPOSITORY_PREFIX="maas/"
INCLUDE_DANGLING=false

while [[ $# -gt 0 ]]; do
  case "$1" in
    --apply) APPLY=true; shift;;
    --retention-days) RETENTION_DAYS="$2"; shift 2;;
    --keep-per-repo) KEEP_PER_REPO="$2"; shift 2;;
    --repository-prefix) REPOSITORY_PREFIX="$2"; shift 2;;
    --include-dangling) INCLUDE_DANGLING=true; shift;;
    *) echo "unknown arg: $1" >&2; exit 1;;
  esac
done

command -v docker >/dev/null 2>&1 || { echo "ERROR: docker 不可用" >&2; exit 1; }

TMP_DIR="$(mktemp -d /tmp/maas-image-gc.XXXXXX)"
trap 'rm -rf "$TMP_DIR"' EXIT

# 容器使用中的镜像引用
docker ps -a --format '{{.Image}}' | sort -u > "$TMP_DIR/container-images.txt"

# 当前配置引用的镜像（trainers/spec/.env）
{
  grep -RhoE 'image:[[:space:]]*"?[^"[:space:]]+' "$ROOT_DIR/deploy/trainers" 2>/dev/null | sed -E 's/^image:[[:space:]]*"?//' || true
  grep -RhoE '"(image|tag)"[[:space:]]*:[[:space:]]*"[^"]+"' "$ROOT_DIR/deploy/images/spec-templates" 2>/dev/null | sed -E 's/.*:[[:space:]]*"([^"]+)"/\1/' || true
  COMPOSE_DIR="$ROOT_DIR/deploy/docker-compose"
  grep -hE '^[A-Z0-9_]+_IMAGE=.*' \
    "$COMPOSE_DIR/.env" "$COMPOSE_DIR/.env.example" \
    "$COMPOSE_DIR"/docker-compose*.yml "$COMPOSE_DIR"/compose/*.yml 2>/dev/null \
    | sed -E 's/^[^=]+=//' || true
} | sed -E 's/^[[:space:]]+//;s/[[:space:]]+$//' | grep -v '^$' | sort -u > "$TMP_DIR/config-images.txt" || true

docker images --format '{{.Repository}}\t{{.Tag}}\t{{.ID}}' > "$TMP_DIR/images.tsv"

REPOSITORY_PREFIX="$REPOSITORY_PREFIX" RETENTION_DAYS="$RETENTION_DAYS" \
KEEP_PER_REPO="$KEEP_PER_REPO" INCLUDE_DANGLING="$INCLUDE_DANGLING" APPLY="$APPLY" \
python3 - "$TMP_DIR" <<'PY'
import datetime as dt
import os
import subprocess
import sys
from collections import defaultdict
from pathlib import Path

tmp = Path(sys.argv[1])
prefix = os.environ["REPOSITORY_PREFIX"]
retention_days = int(os.environ["RETENTION_DAYS"])
keep_per_repo = max(0, int(os.environ["KEEP_PER_REPO"]))
include_dangling = os.environ["INCLUDE_DANGLING"].lower() == "true"

container_refs = {x.strip() for x in (tmp / "container-images.txt").read_text().splitlines() if x.strip()}
config_refs = {x.strip() for x in (tmp / "config-images.txt").read_text().splitlines() if x.strip()}

rows = []
for line in (tmp / "images.tsv").read_text().splitlines():
    parts = line.split("\t")
    if len(parts) != 3:
        continue
    repo, tag, image_id = parts
    if repo == "<none>" or tag == "<none>":
        continue
    if not repo.startswith(prefix):
        continue
    try:
        created = subprocess.check_output(
            ["docker", "image", "inspect", image_id, "--format", "{{.Created}}"],
            text=True, stderr=subprocess.DEVNULL).strip()
        created_at = dt.datetime.fromisoformat(created.replace("Z", "+00:00"))
    except Exception:
        # 时间不可读时不删，避免误判
        continue
    rows.append({"repo": repo, "tag": tag, "id": image_id, "created": created_at})

# 保护每个 repository 最近 N 个 tag
by_repo = defaultdict(list)
for row in rows:
    by_repo[row["repo"]].append(row)
protected_ids = set()
for repo_rows in by_repo.values():
    repo_rows.sort(key=lambda r: r["created"], reverse=True)
    protected_ids.update(r["id"] for r in repo_rows[:keep_per_repo])

# 容器/配置引用保护：按 tag 或 image id
protected_refs = container_refs | config_refs
for row in rows:
    ref = f'{row["repo"]}:{row["tag"]}'
    if ref in protected_refs or row["id"] in protected_refs:
        protected_ids.add(row["id"])

cutoff = dt.datetime.now(dt.timezone.utc) - dt.timedelta(days=retention_days)
candidates = []
for row in rows:
    if row["id"] in protected_ids:
        continue
    if row["created"] >= cutoff:
        continue
    candidates.append(row)

print(f"[IMAGE GC] prefix={prefix} retention={retention_days}d keepPerRepo={keep_per_repo}")
print(f"[IMAGE GC] scanned={len(rows)} protected={len(protected_ids)} candidates={len(candidates)}")
for row in sorted(candidates, key=lambda r: (r["repo"], r["created"])):
    print(f"[IMAGE GC] candidate {row['repo']}:{row['tag']} id={row['id']} created={row['created'].isoformat()}")

if include_dangling:
    dangling = subprocess.check_output(
        ["docker", "images", "-f", "dangling=true", "--format", "{{.ID}}"],
        text=True).split()
    for image_id in sorted(set(dangling)):
        if image_id not in protected_ids:
            candidates.append({"repo": "<dangling>", "tag": image_id,
                               "id": image_id, "created": dt.datetime.now(dt.timezone.utc)})

if not candidates:
    print("[IMAGE GC] nothing to remove")
    sys.exit(0)

apply = os.environ.get("APPLY", "false").lower() == "true"
if not apply:
    print("[IMAGE GC] dry-run；加 --apply 才会执行 docker rmi")
    sys.exit(0)

failed = 0
for row in candidates:
    ref = row["id"] if row["repo"] == "<dangling>" else f'{row["repo"]}:{row["tag"]}'
    try:
        subprocess.run(["docker", "rmi", ref], check=True,
                       stdout=subprocess.DEVNULL, stderr=subprocess.PIPE)
        print(f"[IMAGE GC] removed {ref}")
    except subprocess.CalledProcessError as ex:
        failed += 1
        print(f"[IMAGE GC] failed {ref}: {ex.stderr.decode(errors='ignore').strip()}", file=sys.stderr)
print(f"[IMAGE GC] done removed={len(candidates)-failed} failed={failed}")
PY
