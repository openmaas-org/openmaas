#!/usr/bin/env python3
"""迁移平台侧车文件到统一命名空间。

- 数据集扫描：_scan_report.json / *_scan/{task} -> _scan/{task}/
- 基座模型扫描：_scan_reports/{task} / 根 _scan_report.json -> _scan/{task}/
- 变体报告/SBOM/溯源 -> _scan/{task}/variants/{variant}/
- 数据集转换：_transform_report.json -> _transform/{task}/report.json
- 数据集索引：_index.json/_index_report.json -> _index/{task}/index.json/report.json

默认 dry-run；显式 --apply 才复制、更新 DB 并删除旧对象。
用法：
  python3 deploy/scripts/migrate-sidecar-artifacts.py
  python3 deploy/scripts/migrate-sidecar-artifacts.py --apply
"""
from __future__ import annotations

import argparse
import os
import re
import subprocess
import sys

import boto3
from botocore.client import Config

ENDPOINT = os.environ.get("MINIO_ENDPOINT", "minio.example.com:19000")
ACCESS = os.environ.get("MINIO_ACCESS_KEY", "minioadmin")
SECRET = os.environ.get("MINIO_SECRET_KEY", "minioadmin")
PG = os.environ.get("PG_CONTAINER", "maas-postgres")
DB = os.environ.get("POSTGRES_DB", "maas")
DB_USER = os.environ.get("POSTGRES_USER", "maas")
DATASET_BUCKET = os.environ.get("MINIO_DATASET_BUCKET", "maas-datasets")
MODEL_BUCKET = os.environ.get("MINIO_BUCKET", "maas-models")


def psql(sql: str) -> str:
    """执行 SQL 并返回制表符分隔结果。"""
    out = subprocess.run(
        ["docker", "exec", PG, "psql", "-U", DB_USER, "-d", DB, "-t", "-A", "-F", "\t", "-c", sql],
        capture_output=True, text=True)
    if out.returncode != 0:
        raise RuntimeError(out.stderr.strip())
    return out.stdout.strip()


def parse_uri(uri: str) -> tuple[str, str]:
    """s3://bucket/key -> (bucket,key)。"""
    rest = uri[5:] if uri.startswith("s3://") else uri
    bucket, _, key = rest.partition("/")
    return bucket, key


def base_uri(uri: str) -> str:
    """文件 URI 取父目录，目录 URI 原样返回。"""
    return uri if uri.endswith("/") else uri[: uri.rfind("/") + 1]


def move_object(client, old: str, new: str, apply: bool) -> bool:
    """复制旧对象到新路径并删除旧对象；不存在返回 False。"""
    if old == new:
        return False
    old_bucket, old_key = parse_uri(old)
    new_bucket, new_key = parse_uri(new)
    try:
        client.head_object(Bucket=old_bucket, Key=old_key)
    except Exception:
        return False
    print(f"[MOVE] s3://{old_bucket}/{old_key} -> s3://{new_bucket}/{new_key}")
    if not apply:
        return True
    client.copy_object(Bucket=new_bucket, Key=new_key,
                       CopySource={"Bucket": old_bucket, "Key": old_key})
    client.delete_object(Bucket=old_bucket, Key=old_key)
    return True


def copy_object(client, old: str, new: str, apply: bool) -> bool:
    """复制旧对象到新路径，不删除旧对象（共享侧车迁移用）。"""
    if old == new:
        return False
    old_bucket, old_key = parse_uri(old)
    new_bucket, new_key = parse_uri(new)
    try:
        client.head_object(Bucket=old_bucket, Key=old_key)
    except Exception:
        return False
    print(f"[COPY] s3://{old_bucket}/{old_key} -> s3://{new_bucket}/{new_key}")
    if apply:
        client.copy_object(Bucket=new_bucket, Key=new_key,
                           CopySource={"Bucket": old_bucket, "Key": old_key})
    return True


def remove_object(client, uri: str, apply: bool) -> None:
    """删除对象；dry-run 仅打印。"""
    bucket, key = parse_uri(uri)
    print(f"[REMOVE] s3://{bucket}/{key}")
    if apply:
        client.delete_object(Bucket=bucket, Key=key)


def safe_variant(value: str) -> str:
    """变体名转安全路径段。"""
    return re.sub(r"[^A-Za-z0-9._-]+", "__", value or "default")


def migrate_dataset_scan(client, apply: bool) -> int:
    """迁移数据集扫描报告。"""
    rows = psql("select id,storage_uri,scan_report_uri from dataset.dataset "
                "where deleted=0 and scan_report_uri is not null")
    migrated = 0
    for line in rows.splitlines():
        parts = line.split("\t")
        if len(parts) != 3:
            continue
        did, storage_uri, old = parts
        if "/_scan/" in old:
            continue
        base = base_uri(storage_uri)
        match = re.search(r"_scan/(\d+)/_scan_report\.json$", old)
        if match:
            task_id = match.group(1)
            new = base + f"_scan/{task_id}/_scan_report.json"
        else:
            new = base + "_scan/legacy/_scan_report.json"
        if move_object(client, old, new, apply):
            if apply:
                psql(f"update dataset.dataset set scan_report_uri='{new}' where id={did}")
            migrated += 1
    return migrated


def migrate_model_scan(client, apply: bool) -> int:
    """迁移基座模型扫描任务报告。"""
    rows = psql("select id,storage_prefix,report_uri from base_model.model_asset_scan_task "
                "where report_uri is not null")
    migrated = 0
    shared_root_reports: set[str] = set()
    for line in rows.splitlines():
        parts = line.split("\t")
        if len(parts) != 3:
            continue
        tid, storage_prefix, old = parts
        if "/_scan/" in old:
            continue
        base = base_uri(storage_prefix)
        new = base + f"_scan/{tid}/_scan_report.json"
        if old.rsplit("/", 1)[-1] == "_scan_report.json" and not old.startswith(base + "_scan_reports/"):
            # 根级别名可能被多个历史任务引用：复制，全部迁移后删除
            if copy_object(client, old, new, apply):
                if apply:
                    psql(f"update base_model.model_asset_scan_task set report_uri='{new}' where id={tid}")
                migrated += 1
            shared_root_reports.add(old)
        elif move_object(client, old, new, apply):
            if apply:
                psql(f"update base_model.model_asset_scan_task set report_uri='{new}' where id={tid}")
            migrated += 1
    for old in sorted(shared_root_reports):
        remove_object(client, old, apply)
    return migrated


def migrate_model_variants(client, apply: bool) -> int:
    """迁移变体报告、SBOM 与 provenance。

    根级多变体历史上共享根 `_sbom.cdx.json`/`_provenance.json`，需复制到每个变体目录，
    全部迁移完成后再删除共享旧对象。
    """
    rows = psql("select id,base_model_id,variant,storage_prefix,report_uri "
                "from base_model.model_asset_variant where report_uri is not null")
    migrated = 0
    shared_remove: set[str] = set()
    for line in rows.splitlines():
        parts = line.split("\t")
        if len(parts) != 5:
            continue
        vid, model_id, variant, storage_prefix, old = parts
        if "/_scan/" in old:
            continue
        task = psql("select id from base_model.model_asset_scan_task "
                    f"where base_model_id={model_id} order by id desc limit 1").strip()
        if not task:
            task = "legacy"
        variant_prefix = base_uri(storage_prefix)
        model_root = variant_prefix
        # 根级变体报告 _report.json / _report.{variant}.json 的 storagePrefix 仍为模型根
        if old.rsplit("/", 1)[-1] in {"_report.json", f"_report.{variant}.json"}:
            model_root = variant_prefix
        target_dir = model_root + f"_scan/{task}/variants/{safe_variant(variant)}/"
        new = target_dir + "report.json"
        if move_object(client, old, new, apply):
            if apply:
                psql(f"update base_model.model_asset_variant set report_uri='{new}' where id={vid}")
            migrated += 1
        for legacy, name in (("_sbom.cdx.json", "sbom.cdx.json"),
                             ("_provenance.json", "provenance.json")):
            old_side = variant_prefix + legacy
            new_side = target_dir + name
            # 先复制；多个根级变体可能共享同一旧对象，最后统一删除
            if copy_object(client, old_side, new_side, apply):
                shared_remove.add(old_side)
    for old_side in sorted(shared_remove):
        remove_object(client, old_side, apply)
    return migrated

def migrate_transforms(client, apply: bool) -> int:
    """迁移数据集转换报告。

    同一 outputPrefix 可能对应多个历史转换任务；旧根报告实际为最后一次内容，
    迁移时复制到各 task 目录，最后删除旧对象，至少保证新路径可读。
    """
    rows = psql("select id,output_prefix from dataset.dataset_transform_task "
                "where deleted=0 and status='succeeded'")
    migrated = 0
    old_reports: set[str] = set()
    for line in rows.splitlines():
        parts = line.split("\t")
        if len(parts) != 2:
            continue
        tid, output_prefix = parts
        base = base_uri(output_prefix)
        old = base + "_transform_report.json"
        new = base + f"_transform/{tid}/report.json"
        if copy_object(client, old, new, apply):
            old_reports.add(old)
            if apply:
                psql("update dataset.dataset set provenance_json="
                     f"replace(provenance_json,'{old}','{new}') "
                     f"where provenance_json like '%{old}%'")
            migrated += 1
    for old in sorted(old_reports):
        remove_object(client, old, apply)
    return migrated

def migrate_indexes(client, apply: bool) -> int:
    """迁移数据集索引与索引报告。"""
    rows = psql("select id,output_prefix,index_uri from dataset.dataset_index_task "
                "where deleted=0 and status='succeeded'")
    migrated = 0
    for line in rows.splitlines():
        parts = line.split("\t")
        if len(parts) != 3:
            continue
        tid, output_prefix, old_index = parts
        base = base_uri(output_prefix)
        old_json = base + "_index.json"
        old_report = base + "_index_report.json"
        new_dir = base + str(tid) + "/"
        move_object(client, old_json, new_dir + "index.json", apply)
        move_object(client, old_report, new_dir + "report.json", apply)
        if old_index:
            new_index = new_dir + "index.json"
            legacy_index = base + "_index.json"
            if apply:
                psql(f"update dataset.dataset_index_task set index_uri='{new_index}' where id={tid}")
                psql(f"update dataset.dataset set index_uri='{new_index}' "
                     f"where index_uri='{legacy_index}'")
            if old_index != new_index:
                migrated += 1
    return migrated


def cleanup_legacy(client, apply: bool) -> int:
    """清理迁移后遗留的根目录/旧目录侧车对象。"""
    removed = 0
    targets = [
        (DATASET_BUCKET, "dataset"),
        (MODEL_BUCKET, "model"),
    ]
    for bucket, kind in targets:
        paginator = client.get_paginator("list_objects_v2")
        for page in paginator.paginate(Bucket=bucket):
            for obj in page.get("Contents", []):
                key = obj["Key"]
                name = key.rsplit("/", 1)[-1]
                legacy = False
                if kind == "dataset":
                    legacy = (
                        (name == "_scan_report.json" and "/_scan/" not in key)
                        or name in {"_transform_report.json", "_index.json", "_index_report.json"}
                        or "/jsonl_scan/" in key
                    )
                else:
                    legacy = (
                        (name in {"_scan_report.json", "_report.json",
                                  "_sbom.cdx.json", "_provenance.json"}
                         and "/_scan/" not in key)
                        or (re.search(r"_report\.[^/]+\.json$", key) and "/_scan/" not in key)
                        or "/_scan_reports/" in key
                    )
                if legacy:
                    print(f"[CLEAN] s3://{bucket}/{key}")
                    if apply:
                        client.delete_object(Bucket=bucket, Key=key)
                    removed += 1
    return removed


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--apply", action="store_true", help="执行复制/删除/更新 DB；默认 dry-run")
    parser.add_argument("--dry-run", action="store_true", help="仅打印迁移/清理计划（默认）")
    args = parser.parse_args()
    endpoint = ENDPOINT if ENDPOINT.startswith("http") else "http://" + ENDPOINT
    client = boto3.client("s3", endpoint_url=endpoint,
                          aws_access_key_id=ACCESS, aws_secret_access_key=SECRET,
                          region_name="us-east-1", config=Config(signature_version="s3v4"))
    print(f"[MIGRATE] endpoint={ENDPOINT} apply={args.apply}")
    counts = {
        "dataset-scan": migrate_dataset_scan(client, args.apply),
        "model-scan": migrate_model_scan(client, args.apply),
        "model-variants": migrate_model_variants(client, args.apply),
        "transforms": migrate_transforms(client, args.apply),
        "indexes": migrate_indexes(client, args.apply),
        "cleanup": cleanup_legacy(client, args.apply),
    }
    if args.apply:
        # 修复历史索引 URI 缺少 s3:// 前缀（旧 indexer 回传 key）
        psql(f"update dataset.dataset_index_task set index_uri='s3://{DATASET_BUCKET}/' || index_uri "
             "where index_uri is not null and index_uri not like 's3://%'")
        psql(f"update dataset.dataset set index_uri='s3://{DATASET_BUCKET}/' || index_uri "
             "where index_uri is not null and index_uri not like 's3://%'")
        psql("update dataset.dataset set index_uri=regexp_replace(index_uri, '/_index\\.json$', '/index.json') "
             "where index_uri like '%/_index.json'")
        psql("update dataset.dataset_index_task set index_uri=regexp_replace(index_uri, '/_index\\.json$', '/index.json') "
             "where index_uri like '%/_index.json'")
    for name, count in counts.items():
        print(f"[MIGRATE] {name}: {count}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
