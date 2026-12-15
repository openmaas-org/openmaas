#!/usr/bin/env python3
"""迁移数据集 MinIO 路径：datasets/tenant-<tid>/<数字ID>/ → .../<repoSlug>/。

- 复制对象到新前缀、删除旧对象、更新 dataset.storage_uri；
- 同名 slug 冲突时追加 `-<id后6>`（仅对后来的冲突者）。
用法：python3 migrate-dataset-paths.py [--dry-run]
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
BUCKET = os.environ.get("MINIO_DATASET_BUCKET", "maas-datasets")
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


def slug(name: str, repo: str) -> str:
    base = repo.strip() if repo and repo.strip() else (name or "unknown").strip()
    return re.sub(r"\s+", "-", base)


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--dry-run", action="store_true")
    args = ap.parse_args()
    client = Minio(ENDPOINT, access_key=ACCESS, secret_key=SECRET, secure=False)

    rows = psql("select id, name, coalesce(source_repo_id,''), storage_uri from dataset.dataset "
                "where storage_uri is not null and storage_uri <> ''")
    used = {}
    total = migrated = copied = 0
    for line in rows.splitlines():
        parts = line.split("\t")
        if len(parts) != 4:
            continue
        did, name, repo, uri = parts
        total += 1
        m = re.search(r"/tenant-(\d+)/" + re.escape(did) + r"/", uri)
        if not m:
            continue
        tid = m.group(1)
        s = slug(name, repo)
        # 冲突去重
        if s in used and used[s] != did:
            s = f"{s}-{did[-6:]}"
        used.setdefault(s, did)
        old_dir = f"datasets/tenant-{tid}/{did}/"
        new_dir = f"datasets/tenant-{tid}/{s}/"
        new_uri = uri.replace(old_dir, new_dir)
        print(f"[migrate] dataset={did} {old_dir} -> {new_dir}")
        if args.dry_run:
            continue
        objects = list(client.list_objects(BUCKET, prefix=old_dir, recursive=True))
        if not objects:
            print(f"[migrate] skip {did}: no objects")
            continue
        for obj in objects:
            rel = obj.object_name[len(old_dir):]
            client.copy_object(BUCKET, new_dir + rel, CopySource(BUCKET, obj.object_name))
            copied += 1
        for obj in objects:
            client.remove_object(BUCKET, obj.object_name)
        psql(f"update dataset.dataset set storage_uri='{new_uri}' where id={did}")
        migrated += 1
    print(f"[migrate] total={total} copied={copied} migrated={migrated} dryRun={args.dry_run}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
