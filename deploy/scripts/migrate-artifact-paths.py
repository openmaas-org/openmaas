#!/usr/bin/env python3
"""迁移制品 MinIO 路径：(training|compress)/tenant-<t>/<jobId>/ → .../<jobName>/。

- 复制对象到新前缀、删除旧、更新 artifact.model_artifact.storage_uri；
- 同名任务冲突追加 `-<jobId后6>`。
用法：python3 migrate-artifact-paths.py [--dry-run]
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
BUCKET = os.environ.get("ARTIFACT_BUCKET", "maas-artifacts")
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


def job_names(table: str) -> dict[str, str]:
    m = {}
    for line in psql(f"select id, coalesce(name,'') from {table}").splitlines():
        p = line.split("\t")
        if len(p) == 2:
            m[p[0]] = p[1]
    return m


def slug(name: str, jid: str) -> str:
    s = (name or "").strip()
    return re.sub(r"\s+", "-", s) if s else f"job-{jid}"


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--dry-run", action="store_true")
    args = ap.parse_args()
    client = Minio(ENDPOINT, access_key=ACCESS, secret_key=SECRET, secure=False)
    names = {"training": job_names("training.training_job"),
             "compress": job_names("compress.compression_job")}
    used: dict[tuple[str, str, str], str] = {}
    rows = psql("select id, source_type, storage_uri from artifact.model_artifact "
                "where storage_uri is not null and storage_uri <> ''")
    total = migrated = copied = 0
    for line in rows.splitlines():
        p = line.split("\t")
        if len(p) != 3:
            continue
        aid, stype, uri = p
        total += 1
        m = re.match(r"^s3://([^/]+)/(training|compress)/tenant-(\d+)/(\d+)/(.*)$", uri)
        if not m or m.group(1) != BUCKET:
            continue
        _, kind, tid, jid, rest = m.groups()
        s = slug(names.get(kind, {}).get(jid, ""), jid)
        key = (kind, tid, s)
        if key in used and used[key] != jid:
            s = f"{s}-{jid[-6:]}"
        used.setdefault((kind, tid, s), jid)
        old_dir = f"{kind}/tenant-{tid}/{jid}/"
        new_dir = f"{kind}/tenant-{tid}/{s}/"
        new_uri = uri.replace(old_dir, new_dir)
        print(f"[migrate] artifact={aid} {old_dir} -> {new_dir}")
        if args.dry_run:
            continue
        objs = list(client.list_objects(BUCKET, prefix=old_dir, recursive=True))
        if not objs:
            # 同任务多制品：对象已被同 jobId 的其它行迁移；仍更新 URI
            psql(f"update artifact.model_artifact set storage_uri='{new_uri}' where id={aid}")
            migrated += 1
            continue
        for o in objs:
            client.copy_object(BUCKET, new_dir + o.object_name[len(old_dir):],
                               CopySource(BUCKET, o.object_name))
            copied += 1
        for o in objs:
            client.remove_object(BUCKET, o.object_name)
        psql(f"update artifact.model_artifact set storage_uri='{new_uri}' where id={aid}")
        migrated += 1
    print(f"[migrate] total={total} copied={copied} migrated={migrated} dryRun={args.dry_run}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
