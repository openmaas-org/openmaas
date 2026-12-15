#!/usr/bin/env bash
# 基础镜像目录同步：解析上游 digest（经镜像站重写），生成 lock 与初始 SQL。
# 用法：bash deploy/scripts/catalog-sync.sh
# 环境：
#   CATALOG_FILE（默认 deploy/images/catalog.yaml）
#   LOCK_FILE（默认 deploy/images/catalog.lock.yaml）
#   SQL_FILE（默认 maas-services/image-service/src/main/resources/db/migration/R__base_image_catalog.sql）
#   SOURCE_DOCKER_MIRROR（默认 docker.m.daocloud.io）
#   SOURCE_GHCR_MIRROR（默认 ghcr.nju.edu.cn）
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
CATALOG_FILE="${CATALOG_FILE:-$ROOT/deploy/images/catalog.yaml}"
LOCK_FILE="${LOCK_FILE:-$ROOT/deploy/images/catalog.lock.yaml}"
SQL_FILE="${SQL_FILE:-$ROOT/maas-services/image-service/src/main/resources/db/migration/R__base_image_catalog.sql}"
DOCKER_MIRROR="${SOURCE_DOCKER_MIRROR:-docker.m.daocloud.io}"
GHCR_MIRROR="${SOURCE_GHCR_MIRROR:-ghcr.nju.edu.cn}"

echo "[catalog-sync] catalog=$CATALOG_FILE"
DOCKER_MIRROR="$DOCKER_MIRROR" GHCR_MIRROR="$GHCR_MIRROR" CATALOG_FILE="$CATALOG_FILE" \
LOCK_FILE="$LOCK_FILE" SQL_FILE="$SQL_FILE" python3 - <<'PY'
import os, subprocess, sys, yaml

catalog_file = os.environ["CATALOG_FILE"]
lock_file = os.environ["LOCK_FILE"]
sql_file = os.environ["SQL_FILE"]
docker_mirror = os.environ["DOCKER_MIRROR"]
ghcr_mirror = os.environ["GHCR_MIRROR"]

data = yaml.safe_load(open(catalog_file, encoding="utf-8"))
images = data.get("images", [])

# 复用既有 lock 的 digest，避免每次全部重解
cache = {}
if os.path.exists(lock_file):
    try:
        prev = yaml.safe_load(open(lock_file, encoding="utf-8")) or {}
        for im in prev.get("images", []):
            if im.get("digest"):
                cache[im["name"]] = im["digest"]
    except Exception:  # noqa: BLE001
        cache = {}
for img in images:
    if not img.get("digest") and cache.get(img.get("name")):
        img["digest"] = cache[img["name"]]

def rewrite(ref: str) -> str:
    if ref.startswith("docker.io/"):
        return docker_mirror + "/" + ref[len("docker.io/"):]
    if ref.startswith("ghcr.io/"):
        return ghcr_mirror + "/" + ref[len("ghcr.io/"):]
    return ref

def resolve(ref: str):
    r = rewrite(ref)
    for attempt in range(3):
        try:
            out = subprocess.run(["docker", "buildx", "imagetools", "inspect",
                                  "--format", "{{.Manifest.Digest}}", r],
                                 capture_output=True, text=True, timeout=120)
            if out.returncode == 0 and out.stdout.strip():
                return out.stdout.strip()
        except Exception as ex:  # noqa: BLE001
            print(f"[warn] resolve retry {attempt} {ref}: {ex}")
        import time
        time.sleep(2)
    return ""

resolved = 0
for img in images:
    if not img.get("digest"):
        d = resolve(img["sourceRef"])
        if d:
            img["digest"] = d
            resolved += 1
        else:
            print(f"[warn] no digest: {img['sourceRef']}")
        import time
        time.sleep(1)
    else:
        resolved += 1

data["images"] = images
data["resolved"] = resolved
with open(lock_file, "w", encoding="utf-8") as f:
    yaml.safe_dump(data, f, allow_unicode=True, sort_keys=False, default_flow_style=False)

# 生成幂等初始 SQL（insert missing + update metadata）
def esc(s):
    return "" if s is None else str(s).replace("'", "''")

rows = []
for img in images:
    if not img.get("digest"):
        continue
    rows.append("(" + ", ".join([
        "'%s'" % esc(img["name"]),
        "'%s'" % esc(img["sourceRef"]),
        "'%s'" % esc(img["digest"]),
        "'%s'" % esc(img.get("category")),
        "NULLIF('%s','')" % esc(img.get("framework")),
        "NULLIF('%s','')" % esc(img.get("vendor")),
        "NULLIF('%s','')" % esc(img.get("accelerator")),
        "'%s'" % esc(img.get("platform", "linux/amd64")),
        "true" if img.get("recommended") else "false",
        "'%s'" % esc(img.get("description")),
        "'%s'" % esc(img.get("license")),
    ]) + ")")

values = ",\n".join(rows)
sql = f"""-- 由 deploy/scripts/catalog-sync.sh 生成，请勿手工修改。
-- 基础镜像目录（发行版预置）：幂等插入缺失项并刷新元数据。
CREATE SEQUENCE IF NOT EXISTS base_image_catalog_seq;

INSERT INTO base_image (id, name, source_ref, digest, category, framework, vendor, accelerator,
                        platform, recommended, description, license, status, pull_status,
                        progress_done_bytes, progress_total_bytes, catalog_version, created_at, updated_at)
SELECT nextval('base_image_catalog_seq'), v.name, v.source_ref, v.digest, v.category, v.framework, v.vendor,
       v.accelerator, v.platform, CASE WHEN v.recommended THEN 1 ELSE 0 END, v.description, v.license,
       'registered', 'registered', 0, 0, '{esc(data.get('version'))}', now(), now()
FROM (VALUES
{values}
) AS v(name, source_ref, digest, category, framework, vendor, accelerator, platform, recommended, description, license)
WHERE NOT EXISTS (SELECT 1 FROM base_image b WHERE b.name = v.name AND b.deleted = 0);

UPDATE base_image b SET
    digest = v.digest,
    category = v.category,
    framework = v.framework,
    vendor = v.vendor,
    accelerator = v.accelerator,
    platform = v.platform,
    recommended = CASE WHEN v.recommended THEN 1 ELSE 0 END,
    description = v.description,
    license = v.license,
    catalog_version = '{esc(data.get('version'))}',
    updated_at = now()
FROM (VALUES
{values}
) AS v(name, source_ref, digest, category, framework, vendor, accelerator, platform, recommended, description, license)
WHERE b.name = v.name AND b.deleted = 0;
"""
open(sql_file, "w", encoding="utf-8").write(sql)
print(f"[catalog-sync] resolved={resolved}/{len(images)} lock={lock_file} sql={sql_file}")
PY
