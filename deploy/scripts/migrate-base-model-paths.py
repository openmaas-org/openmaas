#!/usr/bin/env python3
"""迁移基模 MinIO 路径：base-models/tenant-<tid>/<数字ID>/<rev>/ → .../<repoId>/<rev>/。

- 复制对象（服务端 copy）到新前缀，删除旧对象；
- 更新 base_model.model_uri（经 docker exec psql）。
用法：
  python3 migrate-base-model-paths.py --dry-run
  python3 migrate-base-model-paths.py
环境变量：MINIO_ENDPOINT(默认 minio.example.com:19000)、MINIO_ACCESS_KEY/SECRET(minioadmin)、
          MINIO_BUCKET(maas-models)、PG_CONTAINER(maas-postgres)、POSTGRES_*。
"""
from __future__ import annotations

import argparse
import os
import re
import subprocess
import sys

from minio import Minio
from minio.commonconfig import CopySource

ENDPOINT = os.environ.get("MINIO_ENDPOINT", "minio.example.com:19000")
ACCESS = os.environ.get("MINIO_ACCESS_KEY", "minioadmin")
SECRET = os.environ.get("MINIO_SECRET_KEY", "minioadmin")
BUCKET = os.environ.get("MINIO_BUCKET", "maas-models")
PG = os.environ.get("PG_CONTAINER", "maas-postgres")
DB = os.environ.get("POSTGRES_DB", "maas")
DB_USER = os.environ.get("POSTGRES_USER", "maas")


def psql(sql: str) -> str:
    out = subprocess.run(
        ["docker", "exec", PG, "psql", "-U", DB_USER, "-d", DB, "-t", "-A", "-F", "\t", "-c", sql],
        capture_output=True, text=True)
    if out.returncode != 0:
        raise RuntimeError(out.stderr.strip())
    return out.stdout.strip()


def rows():
    sql = ("select id, source_repo_id, model_uri from base_model.base_model "
           "where model_uri is not null and model_uri <> ''")
    for line in psql(sql).splitlines():
        parts = line.split("\t")
        if len(parts) == 3:
            yield parts[0], parts[1], parts[2]


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--dry-run", action="store_true")
    args = ap.parse_args()
    client = Minio(ENDPOINT, access_key=ACCESS, secret_key=SECRET, secure=False)

    total = copied = migrated = 0
    for mid, repo, uri in rows():
        total += 1
        m = re.match(r"^s3://([^/]+)/(.+)$", uri)
        if not m or m.group(1) != BUCKET:
            continue
        old_prefix = m.group(2)
        segments = old_prefix.rstrip("/").split("/")
        # 期望：base-models/tenant-<tid>/<numericId>/<rev>
        if len(segments) < 4 or not segments[-2].isdigit():
            continue
        new_prefix = "/".join(segments[:-2] + [repo, segments[-1]]) + "/"
        new_uri = f"s3://{BUCKET}/{new_prefix}"
        if new_prefix == old_prefix:
            continue
        print(f"[migrate] {mid} {old_prefix} -> {new_prefix}")
        if args.dry_run:
            continue
        objects = list(client.list_objects(BUCKET, prefix=old_prefix, recursive=True))
        if not objects:
            print(f"[migrate] skip {mid}: no objects under {old_prefix}")
            continue
        for obj in objects:
            rel = obj.object_name[len(old_prefix):]
            client.copy_object(BUCKET, new_prefix + rel, CopySource(BUCKET, obj.object_name))
            copied += 1
        for obj in objects:
            client.remove_object(BUCKET, obj.object_name)
        psql(f"update base_model.base_model set model_uri='{new_uri}' where id={mid}")
        migrated += 1
    print(f"[migrate] total={total} copied={copied} migrated={migrated} dryRun={args.dry_run}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
