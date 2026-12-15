# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""训练运行时 SPI（扩展接口）。

三类扩展点：模型加载、数据集加载、训练策略。新增实现只需在对应注册表注册。
"""

from __future__ import annotations

from dataclasses import dataclass, field
from pathlib import Path
from typing import Any, Callable, Optional, Protocol, runtime_checkable

from model_trainer.training.checkpoint import CheckpointConfig
from model_trainer.training.sampling import SamplingConfig
from model_trainer.training.types import TrainArtifact


@dataclass
class TrainContext:
    """策略执行上下文（由编排器组装，供 TrainingStrategy.train 使用）。"""

    config: Any                                   # TrainConfig
    spec: Any                                     # TrainSpec
    storage: Any                                  # MinioStorage
    work: Path
    base_src: str                                 # 已就绪的基模本地路径/URI
    texts: list[str]                              # 训练文本
    records: list[dict[str, Any]] = field(default_factory=list)  # 通用样本（多模态）
    modality: str = "text"                        # 数据/模型模态（多模态扩展）
    eval_texts: list[str] = field(default_factory=list)
    test_texts: list[str] = field(default_factory=list)
    progress: Optional[Callable[..., None]] = None
    checkpoint_report: Optional[Callable[..., None]] = None  # 检查点落库上报（phase=checkpoint）
    resume_dir: Optional[Path] = None                        # 续训：已下载的检查点目录
    log: Callable[[str], None] = lambda _m: None
    cancel: Any = None
    save_event: Any = None
    save_and_exit: Any = None                     # 保存后退出（SIGUSR1 / 哨兵文件）
    save_exit_file: Optional[str] = None          # 哨兵文件路径
    freeze_event: Any = None                      # 就地冻结（SIGUSR2 切换）
    control_file: Optional[str] = None            # 控制文件（{"paused": bool}）
    hp_override_file: Optional[str] = None        # 超参覆盖文件（{"learning_rate": x}）
    qos_preempt: Optional[Callable[[], bool]] = None  # QOS checkpoint 抢占检查
    checkpoint: CheckpointConfig = field(default_factory=lambda: CheckpointConfig())
    sampling_info: dict[str, Any] = field(default_factory=dict)
    eval_info: dict[str, Any] = field(default_factory=dict)
    main_process: bool = True
    deepspeed: Optional[str] = None
    # 执行期填充
    bucket: str = ""
    base_prefix: str = ""
    eval_dataset: Any = None
    test_dataset: Any = None


@runtime_checkable
class ModelLoader(Protocol):
    """基模加载器：把 spec.baseModelUri 变为可训练的本地路径。"""

    name: str

    def prepare(self, *, uri: str, storage: Any, work: Path) -> str:  # pragma: no cover - 接口
        ...


@runtime_checkable
class DatasetLoader(Protocol):
    """数据集加载器：文本经 ``load``，通用样本经 ``load_records``（多模态扩展点）。"""

    name: str

    def load(self, *, uri: str, storage: Any, work: Path, sampling: SamplingConfig,
             max_samples: int, stream_threshold: int) -> tuple[list[str], dict[str, Any]]:  # pragma: no cover
        ...

    def load_records(self, *, uri: str, storage: Any, work: Path, sampling: SamplingConfig,
                     max_samples: int, stream_threshold: int) -> tuple[list[dict[str, Any]], dict[str, Any]]:  # pragma: no cover
        """通用样本记录（如 {"text":...} / {"audio":...} / {"image":..., "text":...}）。"""
        ...

    def load_rows(self, *, uri: str, storage: Any, work: Path) -> list[dict[str, Any]]:  # pragma: no cover
        ...


@runtime_checkable
class TrainingStrategy(Protocol):
    """训练策略：给定上下文执行训练并返回产物。"""

    name: str

    def train(self, ctx: TrainContext) -> TrainArtifact:  # pragma: no cover - 接口
        ...
