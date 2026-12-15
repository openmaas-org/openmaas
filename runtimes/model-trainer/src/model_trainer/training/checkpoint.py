# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""训练检查点（checkpoint）：保存/上传/列举/清理与恢复解析。

- 保存：训练期按 step/epoch 由 HF Trainer 落本地，再上传到 MinIO
  ``{jobPrefix}/checkpoints/step_{step}/``；
- 列举/清理：列出该前缀并按 step 倒序，仅保留最近 K 个；
- 恢复：``resolve_resume`` 解析 resumeFrom（s3 uri / "latest" / 本地目录）。
"""

from __future__ import annotations

import hashlib
import json
import logging
import re
from dataclasses import dataclass
from pathlib import Path
from typing import Any

from maas_runtime.storage import MinioStorage

from model_trainer.training.state import inspect_checkpoint_state

logger = logging.getLogger(__name__)

_STEP_RE = re.compile(r"checkpoint-(\d+)")


@dataclass
class CheckpointConfig:
    """检查点策略。"""

    every_steps: int = 0        # 每 N 步保存（0=禁用）
    every_epochs: int = 0       # 每 M epoch 保存（0=禁用）
    keep: int = 3               # 远程保留最近 K 个
    save_optimizer: bool = True # 是否保存优化器状态（默认完整）
    save_scheduler: bool = True # 是否保存 LR 调度器状态
    resume_mode: str = "auto"   # auto/full/weights

    @classmethod
    def from_spec(cls, raw: Any, *, default_keep: int = 3) -> "CheckpointConfig":
        if not isinstance(raw, dict):
            return cls(keep=default_keep)
        def num(key: str, default: int) -> int:
            try:
                return int(raw.get(key, default))
            except (TypeError, ValueError):
                return default
        def flag(key: str, default: bool) -> bool:
            value = raw.get(key, default)
            if isinstance(value, bool):
                return value
            return str(value).strip().lower() in ("true", "1", "yes", "on")

        mode = str(raw.get("resumeMode", raw.get("resume_mode", "auto")) or "auto").lower()
        return cls(
            every_steps=max(0, num("everySteps", 0)),
            every_epochs=max(0, num("everyEpochs", 0)),
            keep=max(1, num("keep", default_keep)),
            save_optimizer=flag("saveOptimizer", flag("save_optimizer", True)),
            save_scheduler=flag("saveScheduler", flag("save_scheduler", True)),
            resume_mode=mode if mode in ("auto", "full", "weights") else "auto",
        )

    @property
    def enabled(self) -> bool:
        return self.every_steps > 0 or self.every_epochs > 0


def checkpoint_step(dir_name: str) -> int:
    """从 ``checkpoint-500`` 解析 step。"""
    m = _STEP_RE.search(dir_name)
    return int(m.group(1)) if m else 0


def sha256_of_dir(path: Path) -> str:
    """目录内文件内容聚合 sha256（排除清单文件，用于完整性校验）。"""
    digest = hashlib.sha256()
    for file in sorted(p for p in path.rglob("*")
                       if p.is_file() and p.name != "_checkpoint_manifest.json"):
        digest.update(file.name.encode("utf-8"))
        digest.update(file.read_bytes())
    return digest.hexdigest()


def upload_checkpoint(storage: MinioStorage, bucket: str, base_prefix: str,
                      local_dir: Path, step: int, *, device: str,
                      epoch: float | None = None) -> str:
    """上传本地 checkpoint 目录到 MinIO，返回对象前缀；写入 manifest。"""
    prefix = f"{base_prefix.rstrip('/')}/checkpoints/step_{step}"
    for file in sorted(p for p in local_dir.rglob("*") if p.is_file()):
        rel = file.relative_to(local_dir).as_posix()
        storage.upload(bucket, f"{prefix}/{rel}", file)
    manifest = {
        "step": step,
        "epoch": epoch,
        "device": device,
        "sha256": sha256_of_dir(local_dir),
        "files": sorted(p.name for p in local_dir.rglob("*") if p.is_file()),
        **inspect_checkpoint_state(local_dir),
    }
    storage.put_bytes(bucket, f"{prefix}/_checkpoint_manifest.json",
                      json.dumps(manifest, ensure_ascii=False).encode("utf-8"))
    # 指针对象：最新有效检查点（O(1) 恢复；避免枚举整个前缀）
    pointer = {"step": step, "prefix": prefix, "sha256": manifest["sha256"],
               "epoch": epoch, "device": device,
               "stateFormatVersion": manifest.get("stateFormatVersion", 0),
               "checkpointKind": manifest.get("checkpointKind"),
               "resumeMode": manifest.get("resumeMode", "weights")}
    storage.put_bytes(bucket, _pointer_key(base_prefix),
                      json.dumps(pointer, ensure_ascii=False).encode("utf-8"))
    return prefix


def _pointer_key(base_prefix: str) -> str:
    """latest 指针对象 key。"""
    return f"{base_prefix.rstrip('/')}/checkpoints/latest.json"


def read_latest_pointer(storage: MinioStorage, bucket: str, base_prefix: str) -> dict[str, Any] | None:
    """读取 latest 指针；缺失/损坏返回 None。"""
    try:
        data = storage.get_bytes(bucket, _pointer_key(base_prefix))
        obj = json.loads(data.decode("utf-8"))
        if isinstance(obj, dict) and int(obj.get("step", 0) or 0) > 0:
            return obj
    except Exception:  # noqa: BLE001 - 指针缺失/损坏视为无
        pass
    return None


def list_checkpoints(storage: MinioStorage, bucket: str, base_prefix: str) -> list[dict[str, Any]]:
    """列出已有 checkpoint（按 step 倒序）。"""
    root = f"{base_prefix.rstrip('/')}/checkpoints/"
    found: dict[int, dict[str, Any]] = {}
    for name in storage.list_objects(bucket, root):
        rest = name[len(root):]
        seg = rest.split("/", 1)[0]
        if not seg.startswith("step_"):
            continue
        try:
            step = int(seg[len("step_"):])
        except ValueError:
            continue
        item = found.setdefault(step, {"step": step, "size": 0, "files": 0})
        item["size"] += int(storage.stat(bucket, name).size or 0)
        item["files"] += 1
        item["lastModified"] = str(storage.stat(bucket, name).last_modified)
    return sorted(found.values(), key=lambda x: x["step"], reverse=True)


def prune_checkpoints(storage: MinioStorage, bucket: str, base_prefix: str, keep: int) -> int:
    """远程仅保留最近 keep 个 checkpoint，删除更早的；返回删除数量。"""
    items = list_checkpoints(storage, bucket, base_prefix)
    removed = 0
    for item in items[keep:]:
        root = f"{base_prefix.rstrip('/')}/checkpoints/step_{item['step']}/"
        for name in storage.list_objects(bucket, root):
            storage.remove(bucket, name)
            removed += 1
    return removed


def resolve_resume(storage: MinioStorage, bucket: str, base_prefix: str,
                   resume_from: str | None, dest: Path) -> Path | None:
    """解析恢复点：resumeFrom 为 s3 uri / "latest" / 本地目录，返回本地目录。

    下载后校验 ``_checkpoint_manifest.json`` 的 sha256；损坏则回退到上一个检查点。
    """
    dest.mkdir(parents=True, exist_ok=True)
    if resume_from and resume_from.startswith("s3://"):
        r_bucket, r_prefix = MinioStorage.parse_uri(resume_from)
        if _download_verified(storage, r_bucket, r_prefix.rstrip("/") + "/", dest):
            return dest
        logger.warning("[TRAINER CKPT] resumeFrom 校验失败，回退到最新有效检查点")
    if resume_from and not resume_from.startswith("s3://") and Path(resume_from).exists():
        return Path(resume_from)

    # 优先读 latest 指针（O(1)）；失败再回退枚举
    ptr = read_latest_pointer(storage, bucket, base_prefix)
    if ptr is not None:
        step = int(ptr.get("step", 0) or 0)
        prefix = str(ptr.get("prefix") or f"{base_prefix.rstrip('/')}/checkpoints/step_{step}/")
        target = dest / f"step_{step}"
        target.mkdir(parents=True, exist_ok=True)
        if _download_verified(storage, bucket, prefix.rstrip("/") + "/", target):
            logger.info("[TRAINER CKPT] resume from latest pointer step=%s", step)
            return target
        logger.warning("[TRAINER CKPT] 指针检查点校验失败，回退枚举")

    for item in list_checkpoints(storage, bucket, base_prefix):
        step = item["step"]
        prefix = f"{base_prefix.rstrip('/')}/checkpoints/step_{step}/"
        target = dest / f"step_{step}"
        target.mkdir(parents=True, exist_ok=True)
        if _download_verified(storage, bucket, prefix, target):
            logger.info("[TRAINER CKPT] resume from latest valid step=%s", step)
            return target
        logger.warning("[TRAINER CKPT] 检查点 step=%s 校验失败，尝试更早的检查点", step)
    return None


def _download_verified(storage: MinioStorage, bucket: str, prefix: str, dest: Path) -> bool:
    """下载前缀并校验 sha256（无 manifest 视为通过）。"""
    storage.download_prefix(bucket, prefix, dest)
    expected = _manifest_sha256(storage, bucket, prefix)
    if expected is None:
        return True
    actual = sha256_of_dir(dest)
    if actual != expected:
        logger.error("[TRAINER CKPT] 检查点校验失败 prefix=%s expected=%s actual=%s",
                     prefix, expected, actual)
        return False
    return True


def _manifest_sha256(storage: MinioStorage, bucket: str, prefix: str) -> str | None:
    try:
        bucket2, key = MinioStorage.parse_uri("s3://" + bucket + "/" + prefix + "_checkpoint_manifest.json")
        import io  # noqa: PLC0415

        data = io.BytesIO()
        obj = storage._client.get_object(bucket2, key)  # noqa: SLF001 - 复用底层客户端
        try:
            data.write(obj.read())
        finally:
            obj.close()
            obj.release_conn()
        return json.loads(data.getvalue().decode("utf-8")).get("sha256")
    except Exception:  # noqa: BLE001 - 无 manifest/读取失败视为不校验
        return None


def restore_state_dict(module: Any, path: Path, *, device: str = "cpu") -> bool:
    """把 `state_dict` 文件载入模块（不存在返回 False）。"""
    if not Path(path).exists():
        return False
    import torch  # noqa: PLC0415

    state = torch.load(path, map_location=device)
    module.load_state_dict(state, strict=False)
    logger.info("[TRAINER CKPT] restored state=%s", Path(path).name)
    return True


def restore_peft(model: Any, ckpt_dir: Path) -> bool:
    """把 LoRA adapter 权重载入现有 PeftModel（不存在返回 False）。"""
    if model is None or not Path(ckpt_dir).exists():
        return False
    from safetensors.torch import load_file  # noqa: PLC0415

    weights = Path(ckpt_dir) / "adapter_model.safetensors"
    if not weights.exists():
        return False
    try:
        from peft import set_peft_model_state_dict  # noqa: PLC0415

        set_peft_model_state_dict(model, load_file(str(weights)))
        logger.info("[TRAINER CKPT] restored peft adapter dir=%s", Path(ckpt_dir).name)
        return True
    except Exception as ex:  # noqa: BLE001
        logger.warning("[TRAINER CKPT] restore peft failed: %s", ex)
        return False
