"""作业入口运行时辅助（P3）：rank/分布式与 config_templates 落盘，模块不依赖 torch。

被 :mod:`model_trainer.jobs.unified` 复用；独立成模块以便无 torch 环境下单测。
"""

from __future__ import annotations

import json
import logging
import os
from pathlib import Path

logger = logging.getLogger(__name__)


def rank_and_world() -> tuple[int, int]:
    """当前 rank 与 world size（无分布式时为 0/1）。"""
    try:
        rank = int(os.environ.get("RANK", "0") or 0)
        world = int(os.environ.get("WORLD_SIZE", "1") or 1)
    except ValueError:
        return 0, 1
    return rank, max(1, world)


def local_rank() -> int:
    """本机进程序号（torchrun 注入 LOCAL_RANK）。"""
    try:
        return int(os.environ.get("LOCAL_RANK", "0") or 0)
    except ValueError:
        return 0


def is_rank_zero() -> bool:
    """是否主进程（仅其输出结构化作业事件）。"""
    return rank_and_world()[0] == 0


def dist_backend(world_size: int) -> str:
    """分布式后端：显式 MAAS_DIST_BACKEND 优先，否则 gloo。"""
    if world_size <= 1:
        return ""
    return os.environ.get("MAAS_DIST_BACKEND") or "gloo"


def materialize_config_files(config_dir: str | None = None, files_json: str | None = None) -> list[str]:
    """把控制面经 env 下发的 config_templates 落盘，返回写入路径列表。

    @param config_dir 目标目录；缺省用 MAAS_JOB_CONFIG_DIR 或 {MAAS_TRAIN_WORK_DIR}/config
    @param files_json 文件名→内容 JSON；缺省读 MAAS_JOB_CONFIG_FILES
    """
    raw = files_json if files_json is not None else os.environ.get("MAAS_JOB_CONFIG_FILES", "")
    if not raw:
        return []
    try:
        files = json.loads(raw)
    except Exception:  # noqa: BLE001 - 非法 JSON 仅告警
        logger.warning("[JOB CONFIG] invalid MAAS_JOB_CONFIG_FILES, ignored")
        return []
    if not isinstance(files, dict) or not files:
        return []
    if config_dir:
        target = Path(config_dir)
    else:
        target = Path(os.environ.get("MAAS_JOB_CONFIG_DIR")
                      or (Path(os.environ.get("MAAS_TRAIN_WORK_DIR", "/tmp/maas-train")) / "config"))
    target.mkdir(parents=True, exist_ok=True)
    written: list[str] = []
    for name, content in files.items():
        path = target / str(name)
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(str(content), encoding="utf-8")
        written.append(str(path))
    logger.info("[JOB CONFIG] wrote %d config file(s) to %s", len(written), target)
    return written


class NullEmitter:
    """非主进程的静默事件发射器（保持与 JobEmitter 相同接口）。"""

    def progress(self, *args: object, **kwargs: object) -> None:  # noqa: D102
        pass

    def log(self, *args: object, **kwargs: object) -> None:  # noqa: D102
        pass

    def result(self, *args: object, **kwargs: object) -> None:  # noqa: D102
        pass

    def error(self, *args: object, **kwargs: object) -> None:  # noqa: D102
        pass
