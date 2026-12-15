# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""maas-dataset CLI 入口：push / ls。"""

from __future__ import annotations

import argparse
import os
import sys

from maas_dataset_cli.client import GatewayClient, GatewayError
from maas_dataset_cli.uploader import DEFAULT_PART_SIZE, collect_files, upload_all


def _env(name: str, default: str = "") -> str:
    return os.environ.get(name, default)


def _build_client(args: argparse.Namespace) -> GatewayClient:
    gateway = args.gateway or _env("MAAS_GATEWAY", "http://localhost:18080")
    token = args.token or _env("MAAS_TOKEN", "")
    client = GatewayClient(gateway, token)
    if not token:
        user = args.username or _env("MAAS_USERNAME", "")
        password = args.password or _env("MAAS_PASSWORD", "")
        if not user or not password:
            raise GatewayError("缺少认证：提供 --token 或 --username/--password")
        client.login(user, password)
    return client


def _resolve_dataset(client: GatewayClient, args: argparse.Namespace) -> str:
    if args.dataset_id:
        return str(args.dataset_id)
    if not args.dataset:
        raise GatewayError("需指定 --dataset-id 或 --dataset <名称>")
    found = client.find_dataset(args.dataset)
    if found:
        return str(found.get("id"))
    if not args.register:
        raise GatewayError(f"数据集不存在：{args.dataset}（加 --register 自动登记）")
    created = client.register(args.dataset, origin=args.origin, modality=args.modality)
    return str(created.get("id"))


def cmd_push(args: argparse.Namespace) -> int:
    client = _build_client(args)
    try:
        dataset_id = _resolve_dataset(client, args)
        files = collect_files(args.paths, args.include, args.exclude)
        if not files:
            print("没有匹配的文件", file=sys.stderr)
            return 1
        total = sum(p.stat().st_size for p, _ in files)
        print(f"数据集 {dataset_id}：{len(files)} 个文件，共 {total} 字节")
        if args.dry_run:
            for _, rel in files:
                print(f"  {rel}")
            return 0
        if not args.yes:
            answer = input("确认上传？[y/N] ").strip().lower()
            if answer not in ("y", "yes"):
                print("已取消")
                return 1
        entries = upload_all(client, dataset_id, files, args.part_size, args.concurrency,
                             not args.no_resume, args.sha256, lambda msg: print(msg))
        result = client.finalize(dataset_id, entries)
        print(f"完成：status={result.get('status')} sizeBytes={result.get('sizeBytes')}")
        return 0
    finally:
        client.close()


def cmd_ls(args: argparse.Namespace) -> int:
    client = _build_client(args)
    try:
        data = client._request("GET", "/api/v1/datasets",
                               params={"keyword": args.keyword or "", "page": 1, "size": 100})
        records = (data or {}).get("items") or (data or {}).get("records") or []
        for row in records:
            print(f"{row.get('id')}\t{row.get('name')}\t{row.get('origin')}\t{row.get('status')}")
        return 0
    finally:
        client.close()


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(prog="maas-dataset",
                                     description="AI-MaaS 数据集上传 CLI")
    sub = parser.add_subparsers(dest="command", required=True)

    def add_common(p: argparse.ArgumentParser) -> None:
        p.add_argument("--gateway", default="", help="网关地址（默认 env MAAS_GATEWAY 或 http://localhost:18080）")
        p.add_argument("--token", default="", help="访问令牌（默认 env MAAS_TOKEN）")
        p.add_argument("--username", default="", help="登录用户名（env MAAS_USERNAME）")
        p.add_argument("--password", default="", help="登录口令（env MAAS_PASSWORD）")

    push = sub.add_parser("push", help="上传文件/目录到数据集")
    add_common(push)
    push.add_argument("paths", nargs="+", help="本地路径（文件或目录）")
    push.add_argument("--dataset-id", default="", help="目标数据集 ID")
    push.add_argument("--dataset", default="", help="目标数据集名称（可与 --register 联用）")
    push.add_argument("--register", action="store_true", help="数据集不存在时自动登记")
    push.add_argument("--origin", default="local", help="自动登记时的来源（默认 local）")
    push.add_argument("--modality", default="text", help="自动登记时的模态（默认 text）")
    push.add_argument("--include", action="append", default=[], help="包含 glob（可多次）")
    push.add_argument("--exclude", action="append", default=[], help="排除 glob（可多次）")
    push.add_argument("--concurrency", type=int, default=4, help="文件并发数（默认 4）")
    push.add_argument("--part-size", type=int, default=DEFAULT_PART_SIZE, help="分片大小（字节）")
    push.add_argument("--no-resume", action="store_true", help="禁用断点续传")
    push.add_argument("--sha256", action="store_true", help="计算并上报 sha256")
    push.add_argument("--dry-run", action="store_true", help="仅列出将上传的文件")
    push.add_argument("--yes", action="store_true", help="跳过确认")
    push.set_defaults(func=cmd_push)

    ls = sub.add_parser("ls", help="列出数据集")
    add_common(ls)
    ls.add_argument("--keyword", default="", help="名称关键字")
    ls.set_defaults(func=cmd_ls)
    return parser


def main(argv: list[str] | None = None) -> int:
    parser = build_parser()
    args = parser.parse_args(argv)
    try:
        return args.func(args)
    except GatewayError as ex:
        print(f"错误：{ex}", file=sys.stderr)
        return 1
    except KeyboardInterrupt:
        print("已中断", file=sys.stderr)
        return 130


if __name__ == "__main__":
    sys.exit(main())
