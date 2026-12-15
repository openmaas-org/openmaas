# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""完整性校验：索引/分片对应、GGUF 头、ONNX 外部数据。

P0 仅做无需模型运行时的结构校验；哈希优先复用拉取期清单（见 metadata）。
"""

from __future__ import annotations

import json
import re
import struct
import subprocess
import sys
from dataclasses import dataclass
from pathlib import Path

from model_scanner.variants import VariantFiles, format_of

_INDEX_FILES = ("model.safetensors.index.json", "pytorch_model.bin.index.json")
_SHARD_RE = re.compile(r"^(?P<stem>.+)-(?P<idx>\d+)-of-(?P<total>\d+)\.(?P<ext>[a-z0-9]+)$",
                       re.IGNORECASE)


@dataclass
class CheckResult:
    """单项校验结果（对齐 schema.checks）。

    severity: info（通过）/ warn（工具能力不足等不可判定，不阻断）/ error（真实结构错误）。
    reason_code: 机器可读原因（用于前端文案与建议动作）。
    """

    kind: str
    ok: bool
    tool: str
    detail: str
    tool_version: str | None = None
    severity: str = "info"
    reason_code: str | None = None

    def to_dict(self) -> dict:
        return {"kind": self.kind, "ok": self.ok, "tool": self.tool,
                "toolVersion": self.tool_version, "detail": self.detail,
                "severity": self.severity, "reasonCode": self.reason_code}


def verify_variant(storage, bucket: str, vf: VariantFiles, settings) -> tuple[list[CheckResult], dict[str, str]]:
    """校验变体，返回 (检查项列表, {相对路径: 文件状态})。"""
    statuses: dict[str, str] = {rel: "ok" for rel in vf.files}
    checks: list[CheckResult] = []
    all_rel = set(vf.files) | set(vf.shared)

    checks.extend(_check_index(storage, bucket, vf, all_rel, statuses))
    checks.extend(_check_shards(vf, statuses))
    checks.extend(_check_gguf(storage, bucket, vf, settings))
    checks.extend(_check_onnx(storage, bucket, vf, all_rel, settings))
    return checks, statuses


def _read_json(storage, bucket: str, key: str, max_bytes: int) -> dict | None:
    try:
        raw = storage.get_bytes(bucket, key, 0, max_bytes)
        return json.loads(raw)
    except Exception:  # noqa: BLE001 - 不存在/非法视为无索引
        return None


def _check_index(storage, bucket: str, vf: VariantFiles, all_rel: set[str],
                 statuses: dict[str, str]) -> list[CheckResult]:
    """校验 weight index 引用的分片是否齐全。"""
    results: list[CheckResult] = []
    name = next((f for f in (*vf.files, *vf.shared)
                 if f.rsplit("/", 1)[-1] in _INDEX_FILES), None)
    if not name:
        return results
    key = vf.prefix + name if name in vf.files else vf.root_prefix + name
    data = _read_json(storage, bucket, key, 16 * 1024 * 1024)
    if not data or not isinstance(data.get("weight_map"), dict):
        results.append(CheckResult("index", False, "safetensors-index",
                                   f"{name}: 无法解析 weight_map",
                                   severity="error", reason_code="index_unparsable"))
        return results
    shards = sorted({str(v) for v in data["weight_map"].values()})
    # 分片路径相对“索引所在目录”；索引常为根级共享文件，被多个变体复用，
    # 而分片只归属权重变体 → 不能仅凭本变体 all_rel 判定，需按存储实存校验。
    base_dir = key.rsplit("/", 1)[0] + "/" if "/" in key else ""
    missing = []
    for shard in shards:
        if shard in all_rel:
            continue
        if _object_exists(storage, bucket, base_dir + shard) or _object_exists(storage, bucket, shard):
            continue
        missing.append(shard)
        statuses[shard] = "missing"
    results.append(CheckResult(
        "index", not missing, "safetensors-index",
        f"{name}: 引用分片 {len(shards)} 个，缺失 {len(missing)} 个"
        + (f" {missing[:5]}" if missing else ""),
        severity="info" if not missing else "error",
        reason_code=None if not missing else "index_shard_missing"))
    return results


def _object_exists(storage, bucket: str, key: str) -> bool:
    """对象是否存在（HEAD；异常视为不存在）。"""
    try:
        storage.stat(bucket, key)
        return True
    except Exception:  # noqa: BLE001 - 不存在/临时故障
        return False


def _check_shards(vf: VariantFiles, statuses: dict[str, str]) -> list[CheckResult]:
    """校验分片命名 ``*-N-of-M.*`` 的序号完整性。"""
    groups: dict[tuple[str, str, int], set[int]] = {}
    for rel in vf.files:
        m = _SHARD_RE.match(rel.rsplit("/", 1)[-1])
        if m:
            key = (rel.rsplit("/", 1)[0] if "/" in rel else "", m.group("stem"),
                   int(m.group("total")))
            groups.setdefault(key, set()).add(int(m.group("idx")))
    results: list[CheckResult] = []
    for (folder, stem, total), present in groups.items():
        missing = [i for i in range(1, total + 1) if i not in present]
        prefix = f"{folder}/" if folder else ""
        for i in missing:
            statuses[f"{prefix}{stem}-{i:05d}-of-{total:05d}"] = "missing"
        results.append(CheckResult(
            "index", not missing, "shard-sequence",
            f"{prefix}{stem}: 期望 {total} 片，缺失 {len(missing)} 片"
            + (f" {missing[:5]}" if missing else ""),
            severity="info" if not missing else "error",
            reason_code=None if not missing else "shard_missing"))
    return results


def _check_gguf(storage, bucket: str, vf: VariantFiles, settings) -> list[CheckResult]:
    """校验 GGUF 文件头（magic/version/tensor_count/kv_count）。"""
    results: list[CheckResult] = []
    for rel in vf.weights:
        if format_of(rel) != "gguf":
            continue
        try:
            head = storage.get_bytes(bucket, vf.prefix + rel, 0, 24)
        except Exception as ex:  # noqa: BLE001
            results.append(CheckResult("gguf", False, "gguf-header", f"{rel}: 读取失败 {ex}",
                                       severity="error", reason_code="gguf_read_failed"))
            continue
        if len(head) < 24 or head[:4] != b"GGUF":
            results.append(CheckResult("gguf", False, "gguf-header", f"{rel}: 非法 GGUF magic",
                                       severity="error", reason_code="gguf_invalid_magic"))
            continue
        version, tensor_count, kv_count = struct.unpack("<IQQ", head[4:24])
        results.append(CheckResult(
            "gguf", True, "gguf-header",
            f"{rel}: GGUF v{version} tensors={tensor_count} kv={kv_count}",
            tool_version=str(version)))
    return results


def _check_onnx(storage, bucket: str, vf: VariantFiles, all_rel: set[str], settings) -> list[CheckResult]:
    """校验 ONNX 平台图：优先 onnx.checker 深度校验，未装/超阈值降级为结构级。"""
    results: list[CheckResult] = []
    for rel in vf.weights:
        if format_of(rel) != "onnx":
            continue
        external = f"{rel}.data"
        has_external = external in all_rel or any(r.endswith(".onnx_data") for r in all_rel)
        deep = _deep_onnx(storage, bucket, vf.prefix + rel, rel, settings)
        if deep is not None:
            results.append(deep)
            continue
        results.append(CheckResult(
            "onnx", True, "onnx-structure",
            f"{rel}: present, externalData={'yes' if has_external else 'no'}",
            reason_code="onnx_structure_only"))
    return results


# 工具/opset 能力类错误：onnx.checker 未注册算子、opset/IR 不匹配等，属不可判定而非模型损坏。
_INCONCLUSIVE_MARKERS = (
    "MemoryError",
    "Cannot allocate memory",
    "Memory allocation",
    "allocation still failed",
    "OpenBLAS",
    "bad_alloc",
    "Malloc",
    "Killed",
    "No Op registered for",
    "No opset import for domain",
    "with domain_version of",
    "Unsupported opset",
    "is not a registered",
    "No registered op",
)


def _is_inconclusive(message: str) -> bool:
    """判断 onnx.checker 报错是否为工具能力限制（非模型损坏）。"""
    return any(marker in message for marker in _INCONCLUSIVE_MARKERS)


def _short(text: str, limit: int = 800) -> str:
    """截断原始异常文本，保留排障所需信息。"""
    text = " ".join(str(text).split())
    return text if len(text) <= limit else text[:limit] + "…"


def _deep_onnx(storage, bucket: str, key: str, rel: str, settings) -> CheckResult | None:
    """onnx.checker 深度校验；不可用/超阈值返回 None（降级）。

    分级：模型解析失败/真实图错误 → error（failed）；算子/opset 未注册等工具限制
    → warn（不可判定，不阻断，除非 MAAS_ONNX_CHECK_STRICT=true）。
    """
    if not settings.onnx_deep_check:
        return None
    try:
        import onnx  # type: ignore
    except Exception:  # noqa: BLE001 - 未安装则降级
        return None
    try:
        size = storage.object_size(bucket, key)
    except Exception:  # noqa: BLE001
        size = 0
    if settings.onnx_max_bytes > 0 and size > settings.onnx_max_bytes:
        return CheckResult("onnx", True, "onnx-structure",
                           f"{rel}: 超过深度校验上限({size} bytes)，降级为结构级",
                           reason_code="onnx_deep_skipped")
    tmp = Path(settings.staging_dir) / f"onnx-{rel.replace('/', '_')}"
    try:
        tmp.parent.mkdir(parents=True, exist_ok=True)
        storage.download(bucket, key, tmp)
    except Exception as ex:  # noqa: BLE001
        return CheckResult("onnx", False, "onnx.checker",
                           f"{rel}: 模型下载失败 {_short(ex)}",
                           severity="error", reason_code="onnx_download_failed")
    try:
        ok, err, phase, inconclusive = _probe_onnx(tmp, settings)
    finally:
        tmp.unlink(missing_ok=True)
    version = _pkg_version("onnx")
    strict = getattr(settings, "onnx_check_strict", False)
    if ok:
        return CheckResult("onnx", True, "onnx.checker",
                           f"{rel}: 图结构校验通过", tool_version=version)
    if phase == "unavailable":
        return None  # onnx 不可用 → 降级为结构级（由调用方补结构级结果）
    if inconclusive and not strict:
        return CheckResult("onnx", True, "onnx.checker",
                           f"{rel}: 深度校验受限/不可判定（未阻断）{_short(err or '')}",
                           tool_version=version, reason_code="onnx_check_inconclusive",
                           severity="warn")
    msg = _short(err or "")
    if _is_inconclusive(msg) and not strict:
        # 覆盖加载阶段的内存类错误（RLIMIT/MemoryError）与算子/opset 限制
        return CheckResult("onnx", True, "onnx.checker",
                           f"{rel}: 校验不可判定（资源/工具限制，未阻断）{msg}",
                           tool_version=version, severity="warn",
                           reason_code="onnx_checker_inconclusive")
    if phase == "load":
        return CheckResult("onnx", False, "onnx.checker",
                           f"{rel}: 模型解析失败 {msg}",
                           tool_version=version, severity="error",
                           reason_code="onnx_load_failed")
    return CheckResult("onnx", False, "onnx.checker",
                       f"{rel}: 校验失败 {msg}",
                       tool_version=version, severity="error",
                       reason_code="onnx_structural_error")


def _probe_onnx(path: Path, settings) -> tuple[bool, str | None, str, bool]:
    """在受限子进程中执行 ONNX 深度校验。

    :return: (通过?, 错误信息, phase(load/check/unavailable), 是否受限不可判定)
    """
    timeout = int(getattr(settings, "onnx_check_timeout_s", 60) or 60)
    mem_mb = int(getattr(settings, "onnx_check_mem_mb", 2048) or 0)
    cpu_s = int(getattr(settings, "onnx_check_cpu_s", timeout) or timeout)
    import os
    env = dict(os.environ)
    env["MAAS_ONNX_MEM_MB"] = str(mem_mb)
    env["MAAS_ONNX_CPU_S"] = str(cpu_s)
    try:
        proc = subprocess.run(
            [sys.executable, "-m", "model_scanner.onnx_probe", str(path)],
            capture_output=True, text=True, timeout=timeout, env=env, check=False)
    except subprocess.TimeoutExpired:
        return False, f"onnx 校验超时（>{timeout}s）", "check", True
    except Exception as ex:  # noqa: BLE001
        return False, f"{type(ex).__name__}: {ex}", "check", True
    out = (proc.stdout or "").strip()
    try:
        data = json.loads(out.splitlines()[-1]) if out else {}
    except Exception:  # noqa: BLE001
        data = {}
    if proc.returncode == 0 and data.get("ok"):
        return True, None, str(data.get("phase") or "check"), False
    err = data.get("error") or (proc.stderr or "")[-500:] or f"exit={proc.returncode}"
    phase = str(data.get("phase") or "check")
    # 被信号杀死（负返回码，OOM/CPU 限额）→ 受限不可判定
    return False, str(err), phase, (proc.returncode is not None and proc.returncode < 0)


def _pkg_version(name: str) -> str | None:
    """读取已安装包版本（缺失返回 None）。"""
    try:
        from importlib.metadata import version

        return version(name)
    except Exception:  # noqa: BLE001
        return None
