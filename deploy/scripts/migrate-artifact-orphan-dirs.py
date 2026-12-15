#!/usr/bin/env python3
"""迁移 maas-artifacts 下未被制品记录引用、仍为数字 ID 的目录。

规则：有对应任务（training/compress）→ 用任务名 ASCII slug；否则 `job-<id>`。
用法：python3 migrate-artifact-orphan-dirs.py [--dry-run]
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
    out = subprocess.run(["docker", "exec", PG, "psql", "-U", DB_USER, "-d", DB, "-t", "-A", "-F", "\t", "-c", sql],
                         capture_output=True, text=True)
    if out.returncode != 0:
        raise RuntimeError(out.stderr.strip())
    return out.stdout.strip()


def names(table: str) -> dict[str, str]:
    m = {}
    for line in psql(f"select id, coalesce(name,'') from {table}").splitlines():
        p = line.split("\t")
        if len(p) == 2:
            m[p[0]] = p[1]
    return m


def slug(name: str, jid: str) -> str:
    s = re.sub(r"\s+", "-", (name or "").strip())
    return s or f"job-{jid}"


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--dry-run", action="store_true")
    args = ap.parse_args()
    c = Minio(ENDPOINT, access_key=ACCESS, secret_key=SECRET, secure=False)
    maps = {"training": names("training.training_job"), "compress": names("compress.compression_job")}
    used: set[tuple[str, str, str]] = set()
    moved = copied = 0
    for kind in ("training", "compress"):
        tenants = [o.object_name.rstrip("/") for o in c.list_objects(BUCKET, prefix=f"{kind}/", recursive=False)]
        for tenant in tenants:
            for o in c.list_objects(BUCKET, prefix=f"{tenant}/", recursive=False):
                jid = o.object_name.rstrip("/").split("/")[-1]
                if not jid.isdigit():
                    continue
                tid = tenant.split("-")[-1]
                s = slug(maps[kind].get(jid, ""), jid)
                key = (kind, tid, s)
                if key in used:
                    s = f"{s}-{jid[-6:]}"
                used.add((kind, tid, s))
                old_dir = f"{tenant}/{jid}/"
                new_dir = f"{tenant}/{s}/"
                print(f"[migrate] {old_dir} -> {new_dir}")
                if args.dry_run:
                    continue
                objs = list(c.list_objects(BUCKET, prefix=old_dir, recursive=True))
                for ob in objs:
                    c.copy_object(BUCKET, new_dir + ob.object_name[len(old_dir):],
                                  CopySource(BUCKET, ob.object_name))
                    copied += 1
                for ob in objs:
                    c.remove_object(BUCKET, ob.object_name)
                moved += 1
    print(f"[migrate] dirs={moved} copied={copied} dryRun={args.dry_run}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
