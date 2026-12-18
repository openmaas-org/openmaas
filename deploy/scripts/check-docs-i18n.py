#!/usr/bin/env python3
# -*- coding: utf-8 -*-
# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""文档双语规范校验。

用法：
  python3 deploy/scripts/check-docs-i18n.py
  python3 deploy/scripts/check-docs-i18n.py --strict

默认校验 manifest 结构、源文件、已翻译条目的译文/语言切换链接/源哈希。
`--strict` 额外要求全部 P0 条目均为 translated。
"""

from __future__ import annotations

import argparse
import hashlib
import json
import sys
from pathlib import Path
from typing import Any

ROOT = Path(__file__).resolve().parents[2]
MANIFEST_PATH = ROOT / "docs" / "i18n-manifest.json"
LOCALES = {"zh-CN", "en"}
PRIORITIES = {"P0", "P1", "P2"}
STATUSES = {"pending", "translated", "stale"}
REQUIRED_FIELDS = (
    "id",
    "priority",
    "source",
    "sourceLocale",
    "translation",
    "translationLocale",
    "status",
)
HEADER_LINES = 30


class Checker:
    """文档双语清单校验器。"""

    def __init__(self, manifest_path: Path, strict: bool) -> None:
        self.manifest_path = manifest_path
        self.strict = strict
        self.errors: list[str] = []
        self.warnings: list[str] = []

    def fail(self, message: str) -> None:
        self.errors.append(message)

    def warn(self, message: str) -> None:
        self.warnings.append(message)

    def run(self) -> int:
        manifest = self.load_manifest()
        if manifest is None:
            return self.report({})
        entries = manifest.get("entries")
        if not isinstance(entries, list) or not entries:
            self.fail("manifest.entries 必须是非空数组")
            return self.report({})
        self.validate_entries(entries)
        return self.report(self.summary(entries))

    def load_manifest(self) -> dict[str, Any] | None:
        if not self.manifest_path.is_file():
            self.fail(f"manifest 不存在: {self.manifest_path.relative_to(ROOT)}")
            return None
        try:
            data = json.loads(self.manifest_path.read_text(encoding="utf-8"))
        except Exception as exc:  # noqa: BLE001 - 输出可读的清单错误
            self.fail(f"manifest 不是合法 JSON: {exc}")
            return None
        if not isinstance(data, dict):
            self.fail("manifest 顶层必须是对象")
            return None
        if data.get("version") != 1:
            self.fail("manifest.version 必须为 1")
        policy = data.get("policy")
        if not isinstance(policy, str) or not policy:
            self.fail("manifest.policy 必须指向规范文件")
        elif not (ROOT / policy).is_file():
            self.fail(f"manifest.policy 文件不存在: {policy}")
        return data

    def validate_entries(self, entries: list[Any]) -> None:
        seen_ids: set[str] = set()
        seen_paths: set[str] = set()
        for index, raw in enumerate(entries):
            label = f"entries[{index}]"
            if not isinstance(raw, dict):
                self.fail(f"{label} 必须是对象")
                continue
            self.validate_fields(raw, label)
            self.validate_mappings(raw, label)
            entry_id = raw.get("id")
            if isinstance(entry_id, str) and entry_id:
                if entry_id in seen_ids:
                    self.fail(f"{label} 重复 id: {entry_id}")
                seen_ids.add(entry_id)
            for key in ("source", "translation"):
                path = raw.get(key)
                if isinstance(path, str) and path:
                    normalized = path.replace("\\", "/")
                    if normalized in seen_paths:
                        self.fail(f"{label} 路径重复: {normalized}")
                    seen_paths.add(normalized)
            self.validate_paths(raw, label)
            self.validate_entry_files(raw, label)

    def validate_fields(self, entry: dict[str, Any], label: str) -> None:
        for field in REQUIRED_FIELDS:
            if not isinstance(entry.get(field), str) or not entry[field].strip():
                self.fail(f"{label} 缺少字段: {field}")
        if entry.get("priority") not in PRIORITIES:
            self.fail(f"{label} priority 非法: {entry.get('priority')}")
        if entry.get("status") not in STATUSES:
            self.fail(f"{label} status 非法: {entry.get('status')}")
        if entry.get("sourceLocale") not in LOCALES:
            self.fail(f"{label} sourceLocale 非法: {entry.get('sourceLocale')}")
        if entry.get("translationLocale") not in LOCALES:
            self.fail(f"{label} translationLocale 非法: {entry.get('translationLocale')}")
        if entry.get("translationLocale") == entry.get("sourceLocale"):
            self.fail(f"{label} 源语言与译文语言不能相同")

    def validate_mappings(self, entry: dict[str, Any], label: str) -> None:
        self.validate_mapping(entry.get("publicRepo"), label, "publicRepo",
                              ("defaultLocale", "zhPath", "enPath"))
        self.validate_mapping(entry.get("docsSite"), label, "docsSite",
                              ("zhPath", "enPath", "zhUrl", "enUrl"))

    def validate_mapping(self, mapping: Any, label: str, field: str,
                         keys: tuple[str, ...]) -> None:
        if mapping is None:
            return
        if not isinstance(mapping, dict):
            self.fail(f"{label} {field} 必须是对象或 null")
            return
        for key in keys:
            value = mapping.get(key)
            if not isinstance(value, str) or not value.strip():
                self.fail(f"{label} {field}.{key} 必须是非空字符串")
        if field == "publicRepo" and mapping.get("defaultLocale") not in LOCALES:
            self.fail(f"{label} publicRepo.defaultLocale 非法: {mapping.get('defaultLocale')}")
        for key in ("zhPath", "enPath"):
            value = mapping.get(key)
            if isinstance(value, str) and value:
                path = Path(value)
                if path.is_absolute() or ".." in path.parts:
                    self.fail(f"{label} {field}.{key} 必须是仓库内相对路径: {value}")
        if field == "docsSite":
            for key, prefix in (("zhUrl", "/zh-CN"), ("enUrl", "/en")):
                value = mapping.get(key)
                if isinstance(value, str) and value and not value.startswith(prefix):
                    self.fail(f"{label} docsSite.{key} 必须以 {prefix} 开头: {value}")

    def validate_paths(self, entry: dict[str, Any], label: str) -> None:
        for field in ("source", "translation"):
            value = entry.get(field)
            if not isinstance(value, str) or not value:
                continue
            path = Path(value)
            if path.is_absolute() or ".." in path.parts:
                self.fail(f"{label} {field} 必须是仓库内相对路径: {value}")

    def validate_entry_files(self, entry: dict[str, Any], label: str) -> None:
        source = entry.get("source")
        translation = entry.get("translation")
        if not isinstance(source, str) or not isinstance(translation, str):
            return
        source_path = ROOT / source
        if not source_path.is_file():
            self.fail(f"{label} 源文件不存在: {source}")
            return
        status = entry.get("status")
        translation_path = ROOT / translation
        if status == "translated":
            self.validate_translated(entry, label, source_path, translation_path)
        elif status == "stale":
            if not translation_path.is_file():
                self.warn(f"{label} 标记 stale 但译文不存在: {translation}")
        elif translation_path.is_file():
            self.warn(f"{label} 译文已存在但 status 仍为 pending: {translation}")

    def validate_translated(
        self, entry: dict[str, Any], label: str, source_path: Path, translation_path: Path
    ) -> None:
        if not translation_path.is_file():
            self.fail(f"{label} 译文不存在: {entry.get('translation')}")
            return
        expected_hash = entry.get("sourceSha256")
        actual_hash = file_sha256(source_path)
        if not isinstance(expected_hash, str) or not expected_hash:
            self.fail(f"{label} 已翻译条目缺少 sourceSha256")
        elif expected_hash != actual_hash:
            self.fail(
                f"{label} 源文档已变化，译文可能过期: {entry.get('source')} "
                f"expected={expected_hash[:12]} actual={actual_hash[:12]}"
            )
        self.validate_switches(entry, label, source_path, translation_path)

    def validate_switches(
        self, entry: dict[str, Any], label: str, source_path: Path, translation_path: Path
    ) -> None:
        source_head = read_head(source_path)
        translation_head = read_head(translation_path)
        source_name = source_path.name
        translation_name = translation_path.name
        expected = (f"[简体中文](./{source_name})", f"[English](./{translation_name})")
        for message, head in (
            (f"源文件顶部缺少语言切换链接: {entry.get('source')}", source_head),
            (f"译文顶部缺少语言切换链接: {entry.get('translation')}", translation_head),
        ):
            if any(link not in head for link in expected):
                self.fail(f"{label} {message}")

    def summary(self, entries: list[Any]) -> dict[str, Any]:
        summary: dict[str, Any] = {
            "total": len(entries),
            "P0": {"total": 0, "pending": 0, "translated": 0, "stale": 0},
            "P1": {"total": 0, "pending": 0, "translated": 0, "stale": 0},
            "P2": {"total": 0, "pending": 0, "translated": 0, "stale": 0},
        }
        pending_p0: list[str] = []
        for entry in entries:
            if not isinstance(entry, dict):
                continue
            priority = entry.get("priority")
            status = entry.get("status")
            if priority in summary and isinstance(summary[priority], dict):
                bucket = summary[priority]
                bucket["total"] += 1
                if status in ("pending", "translated", "stale"):
                    bucket[status] += 1
                if priority == "P0" and status != "translated" and isinstance(entry.get("id"), str):
                    pending_p0.append(entry["id"])
        summary["pendingP0"] = pending_p0
        if self.strict and pending_p0:
            self.fail(f"--strict 要求全部 P0 已翻译，尚未完成 {len(pending_p0)} 项: {', '.join(pending_p0[:20])}")
        return summary

    def report(self, summary: dict[str, Any]) -> int:
        for message in self.warnings:
            print(f"[WARN] {message}")
        for message in self.errors:
            print(f"[FAIL] {message}")
        if summary:
            print(
                "[docs-i18n] "
                f"total={summary['total']} "
                f"P0={summary['P0']['translated']}/{summary['P0']['total']} "
                f"P1={summary['P1']['translated']}/{summary['P1']['total']}"
            )
            if summary["pendingP0"]:
                pending = summary["pendingP0"]
                preview = ", ".join(pending[:12])
                suffix = "" if len(pending) <= 12 else f" ... (+{len(pending) - 12})"
                print(f"[docs-i18n] P0 pending ({len(pending)}): {preview}{suffix}")
        if self.errors:
            print(f"[docs-i18n] FAILED errors={len(self.errors)} warnings={len(self.warnings)}")
            return 1
        print(f"[docs-i18n] OK warnings={len(self.warnings)}")
        return 0


def file_sha256(path: Path) -> str:
    """计算文件 SHA-256 十六进制值。"""
    return hashlib.sha256(path.read_bytes()).hexdigest()


def read_head(path: Path) -> str:
    """读取文件前 N 行，用于检查语言切换链接。"""
    try:
        with path.open("r", encoding="utf-8") as handle:
            lines = [next(handle, "") for _ in range(HEADER_LINES)]
        return "".join(lines)
    except OSError:
        return ""


def main() -> int:
    parser = argparse.ArgumentParser(description="校验文档双语清单")
    parser.add_argument(
        "--strict",
        action="store_true",
        help="要求全部 P0 文档状态为 translated",
    )
    args = parser.parse_args()
    return Checker(MANIFEST_PATH, args.strict).run()


if __name__ == "__main__":
    sys.exit(main())
