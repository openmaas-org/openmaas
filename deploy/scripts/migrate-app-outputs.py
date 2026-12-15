#!/usr/bin/env python3
"""迁移文生图历史产物：maas-models/images/... → maas-app/outputs/imagegen/...。

默认只复制、校验并更新 DB，不删除旧对象；确认后可显式 --delete-old。
用法：
  python3 deploy/scripts/migrate-app-outputs.py --dry-run
  python3 deploy/scripts/migrate-app-outputs.py --limit 100
  python3 deploy/scripts/migrate-app-outputs.py --delete-old
环境变量：MINIO_ENDPOINT、MINIO_ACCESS_KEY/SECRET、PG_CONTAINER、POSTGRES_*。
"""
from __future__ import annotations

import argparse
import datetime as dt
import json
import os
import subprocess
import sys
from dataclasses import dataclass, asdict

from minio import Minio
from minio.commonconfig import CopySource


OLD_BUCKET = os.environ.get("OLD_BUCKET", "maas-models")
NEW_BUCKET = os.environ.get("NEW_BUCKET", "maas-app")
OUTPUT_ROOT = "outputs"
APP = "imagegen"
MINIO_ENDPOINT = os.environ.get("MINIO_ENDPOINT", "minio.example.com:19000")
ACCESS = os.environ.get("MINIO_ACCESS_KEY", "minioadmin")
SECRET = os.environ.get("MINIO_SECRET_KEY", "minioadmin")
PG = os.environ.get("PG_CONTAINER", "maas-postgres")
DB = os.environ.get("POSTGRES_DB", "maas")
DB_USER = os.environ.get("POSTGRES_USER", "maas")


def psql(sql: str) -> str:
    result = subprocess.run(
        ["docker", "exec", PG, "psql", "-U", DB_USER, "-d", DB, "-t", "-A", "-F", "\t", "-c", sql],
        capture_output=True, text=True)
    if result.returncode != 0:
        raise RuntimeError(result.stderr.strip())
    return result.stdout.strip()


def rows(limit: int) -> list[tuple[str, str, str, str, str]]:
    sql = (
        "select id, tenant_id, output_bucket, output_key, created_at "
        "from serving.imagegen_task "
        f"where output_bucket='{OLD_BUCKET}' and output_key like 'images/%' "
        "order by created_at asc"
    )
    if limit > 0:
        sql += f" limit {limit}"
    result = []
    for line in psql(sql).splitlines():
        parts = line.split("\t")
        if len(parts) == 5:
            result.append(tuple(parts))
    return result


def db_quote(value: str) -> str:
    return "'" + value.replace("'", "''") + "'"


def new_key(tenant_id: str, created_at: str, task_id: str) -> str:
    created = dt.datetime.fromisoformat(created_at.replace("Z", "+00:00")).astimezone(dt.timezone.utc)
    return (f"{OUTPUT_ROOT}/{APP}/tenant-{tenant_id}/{created:%Y/%m/%d}/"
            f"{task_id}/{task_id}.png")


def snapshot_key(task_prefix: str, step: str) -> str:
    return f"{task_prefix}/snapshots/step-{int(step):04d}.png"


@dataclass
class MigrationRecord:
    taskId: str
    oldBucket: str
    oldKey: str
    newBucket: str
    newKey: str
    copied: bool
    snapshots: int
    skippedReason: str = ""


def copy_verified(client: Minio, old_key: str, new_key_value: str) -> None:
    src = client.stat_object(OLD_BUCKET, old_key)
    try:
        dst = client.stat_object(NEW_BUCKET, new_key_value)
        if dst.size == src.size and dst.etag == src.etag:
            return
        raise RuntimeError(f"目标已存在且校验不一致: {NEW_BUCKET}/{new_key_value}")
    except Exception as ex:  # noqa: BLE001 - 目标不存在是正常情况
        if "目标已存在" in str(ex):
            raise
    client.copy_object(NEW_BUCKET, new_key_value, CopySource(OLD_BUCKET, old_key))
    dst = client.stat_object(NEW_BUCKET, new_key_value)
    if dst.size != src.size or dst.etag != src.etag:
        raise RuntimeError(f"复制校验失败: {old_key} -> {new_key_value}")


def migrate_task(client: Minio, task_id: str, tenant_id: str, old_bucket: str,
                 old_key_value: str, created_at: str, delete_old: bool,
                 dry_run: bool) -> MigrationRecord:
    key = new_key(tenant_id, created_at, task_id)
    record = MigrationRecord(task_id, old_bucket, old_key_value, NEW_BUCKET, key, False, 0)
    if dry_run:
        record.skippedReason = "dry-run"
        return record
    copy_verified(client, old_key_value, key)

    snapshots = []
    for line in psql(
            "select id, step, bucket, object_key from serving.imagegen_task_snapshot "
            f"where task_id={task_id} and bucket={db_quote(old_bucket)} order by step").splitlines():
        parts = line.split("\t")
        if len(parts) != 4:
            continue
        snapshot_id, step, bucket, object_key = parts
        dst_key = snapshot_key(key.rsplit("/", 1)[0], step)
        copy_verified(client, object_key, dst_key)
        snapshots.append((snapshot_id, bucket, object_key, dst_key))

    psql(f"update serving.imagegen_task set output_bucket={db_quote(NEW_BUCKET)}, "
         f"output_key={db_quote(key)} where id={task_id}")
    for snapshot_id, _, _, dst_key in snapshots:
        psql(f"update serving.imagegen_task_snapshot set bucket={db_quote(NEW_BUCKET)}, "
             f"object_key={db_quote(dst_key)} where id={snapshot_id}")
    psql("update serving.imagegen_task t set latest_snapshot_key=s.object_key "
         "from serving.imagegen_task_snapshot s "
         f"where t.id={task_id} and t.latest_snapshot_id=s.id")

    if delete_old:
        client.remove_object(old_bucket, old_key_value)
        for _, bucket, object_key, _ in snapshots:
            client.remove_object(bucket, object_key)

    record.copied = True
    record.snapshots = len(snapshots)
    return record


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--dry-run", action="store_true")
    parser.add_argument("--limit", type=int, default=0)
    parser.add_argument("--delete-old", action="store_true")
    parser.add_argument("--manifest", default="")
    args = parser.parse_args()
    client = Minio(MINIO_ENDPOINT, access_key=ACCESS, secret_key=SECRET, secure=False)
    if not client.bucket_exists(NEW_BUCKET):
        raise RuntimeError(f"目标桶不存在: {NEW_BUCKET}")

    records = []
    for task_id, tenant_id, old_bucket, old_key_value, created_at in rows(args.limit):
        try:
            record = migrate_task(client, task_id, tenant_id, old_bucket, old_key_value,
                                  created_at, args.delete_old, args.dry_run)
        except Exception as ex:  # noqa: BLE001 - 单任务失败继续，最后汇总非零
            record = MigrationRecord(task_id, old_bucket, old_key_value, NEW_BUCKET, "",
                                     False, 0, str(ex))
        records.append(record)
        print(json.dumps(asdict(record), ensure_ascii=False))

    if args.manifest:
        with open(args.manifest, "w", encoding="utf-8") as fh:
            json.dump([asdict(record) for record in records], fh, ensure_ascii=False, indent=2)
    failed = [record for record in records if not record.copied and record.skippedReason != "dry-run"]
    print(f"[migrate] total={len(records)} failed={len(failed)} dryRun={args.dry_run}")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
