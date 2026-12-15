# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""训练编排门面（原 LoRA 训练器）。

M1-1 全量抽取后职责：
- 编排：解析并调用 **注册表** 中的 ModelLoader / DatasetLoader / TrainingStrategy；
- 保留公共 API（``LoRATrainer`` / ``TrainArtifact`` / ``training_deps_available`` 等）与既有辅助函数，
  以兼容调用方与单测。

新增方法/模型格式/数据来源 = 新增模块 + 注册一行（见 ``config/registry.py``）。
"""

from __future__ import annotations

import logging
from pathlib import Path
from typing import Any, Callable, Optional

from maas_runtime.storage import MinioStorage
from maas_runtime.training import TrainConfig
from model_trainer.training.checkpoint import CheckpointConfig
from model_trainer.training.loaders.dataset_text import (  # noqa: F401 - 兼容旧导入
    _TEXT_EXTS,
    _load_parquet_rows,
    _pick_parquet_files,
    _pick_text_file,
    _row_to_text,
)
from model_trainer.config.registry import (
    DATASET_LOADER,
    MODEL_LOADER,
    STRATEGY,
    get as registry_get,
    load_builtin,
)
from model_trainer.training.sampling import SamplingConfig, apply_sampling
from model_trainer.training.contracts import TrainContext
from model_trainer.training.strategies.hf_peft import _train_percent  # noqa: F401 - 兼容旧导入
from model_trainer.training.types import TrainArtifact  # noqa: F401 - 公共类型

logger = logging.getLogger(__name__)

_TRAIN_DEPS = ("torch", "transformers", "peft", "datasets")

# 默认内置实现（如需扩展可经 env/参数覆盖）
_DEFAULT_MODEL_LOADER = "hf"
_DEFAULT_DATASET_LOADER = "text"
_DEFAULT_STRATEGY = "hf-peft"


def training_deps_available() -> bool:
    """是否已安装真实训练依赖。"""
    try:
        for dep in _TRAIN_DEPS:
            __import__(dep)
        return True
    except Exception:  # noqa: BLE001 - 任一缺失即视为不可用
        return False


class LoRATrainer:
    """训练编排门面：解析加载器/策略并执行（同步，调用方置于线程中）。"""

    def __init__(
        self,
        config: TrainConfig,
        storage: MinioStorage,
        work_dir: str | Path,
        *,
        progress: Optional[Callable[[str, int, Optional[int], Optional[int],
                                    Optional[dict[str, Any]]], None]] = None,
        log: Optional[Callable[[str], None]] = None,
        cancel_event: Any = None,
        max_samples: int = 0,
        sampling: dict[str, Any] | None = None,
        stream_threshold_bytes: int = 0,
        checkpoint: dict[str, Any] | None = None,
        save_event: Any = None,
        save_and_exit: Any = None,
        save_exit_file: str | None = None,
        freeze_event: Any = None,
        control_file: str | None = None,
        hp_override_file: str | None = None,
        qos_preempt: Optional[Callable[[], bool]] = None,
        checkpoint_report: Optional[Callable[..., None]] = None,
        main_process: bool = True,
        deepspeed: str | None = None,
        model_loader: str = _DEFAULT_MODEL_LOADER,
        dataset_loader: str = _DEFAULT_DATASET_LOADER,
        strategy: str = _DEFAULT_STRATEGY,
    ) -> None:
        self._config = config
        self._storage = storage
        self._work = Path(work_dir)
        self._progress = progress
        self._log = log or (lambda msg: logger.info(msg))
        self._cancel = cancel_event
        self._save_event = save_event
        self._save_and_exit = save_and_exit
        self._save_exit_file = save_exit_file
        self._freeze_event = freeze_event
        self._control_file = control_file
        self._hp_override_file = hp_override_file
        self._qos_preempt = qos_preempt
        self._checkpoint_report = checkpoint_report
        self._main_process = main_process
        self._deepspeed = deepspeed
        self._max_samples = max_samples
        self._stream_threshold = stream_threshold_bytes
        self._sampling = SamplingConfig.from_spec(sampling, "train")
        self._val_sampling = SamplingConfig.from_spec(sampling, "validation")
        self._sampling_info: dict[str, Any] = {}
        self._eval_info: dict[str, Any] = {}
        self._ckpt = CheckpointConfig.from_spec(checkpoint)
        self._model_loader = model_loader
        self._dataset_loader = dataset_loader
        self._strategy = strategy

    def _report(self, phase: str, percent: int, step: Optional[int] = None,
                total: Optional[int] = None,
                metrics: Optional[dict[str, Any]] = None) -> None:
        """上报阶段进度（phase/percent + 可选 step/total/metrics），异常不影响训练。"""
        if self._progress is None:
            return
        try:
            self._progress(phase, int(percent), step, total, metrics)
        except Exception as ex:  # noqa: BLE001 - 进度上报失败不阻断训练
            logger.warning("[TRAINER LORA] progress report failed phase=%s: %s", phase, ex)

    # ---- 外部入口 ----
    def run(self, spec: Any) -> TrainArtifact:
        """编排执行：模型加载 → 数据加载 → 策略训练 → 产物。"""
        from shutil import rmtree  # noqa: PLC0415

        load_builtin()
        model_loader = registry_get(MODEL_LOADER, self._model_loader)
        dataset_loader = registry_get(DATASET_LOADER, self._dataset_loader)
        strategy = registry_get(STRATEGY, self._strategy)

        if self._work.exists():
            rmtree(self._work, ignore_errors=True)
        self._work.mkdir(parents=True, exist_ok=True)

        self._report("prepare-data", 2)
        base_src = model_loader.prepare(uri=spec.baseModelUri, storage=self._storage, work=self._work)
        records, info = dataset_loader.load_records(
            uri=spec.datasetUri, storage=self._storage, work=self._work,
            sampling=self._sampling, max_samples=self._max_samples,
            stream_threshold=self._stream_threshold)
        self._sampling_info = info
        texts = [str(r.get("text", "")) for r in records]
        self._report("prepare-data", 4)
        self._log(f"数据加载完成 samples={len(records)} sampling={self._sampling_info}")

        eval_texts: list[str] = []
        val_uri = getattr(spec, "validationUri", None)
        if val_uri:
            try:
                val_rows = dataset_loader.load_rows(uri=val_uri, storage=self._storage, work=self._work)
                val_sampled, val_info = apply_sampling(val_rows, self._val_sampling)
                self._eval_info["validation"] = val_info
                eval_texts = [_row_to_text(r) for r in val_sampled]
                if eval_texts:
                    self._log(f"验证集载入 samples={len(eval_texts)} sampling={val_info}")
            except Exception as ex:  # noqa: BLE001 - 验证集不可用不阻断训练
                logger.warning("[TRAINER LORA] 验证集载入失败：%s", ex)

        test_texts: list[str] = []
        test_uri = getattr(spec, "testUri", None)
        if test_uri:
            try:
                test_rows = dataset_loader.load_rows(uri=test_uri, storage=self._storage,
                                                     work=self._work)
                test_texts = [_row_to_text(r) for r in test_rows]
                if test_texts:
                    self._log(f"测试集载入 samples={len(test_texts)}")
            except Exception as ex:  # noqa: BLE001 - 测试集不可用不阻断训练
                logger.warning("[TRAINER LORA] 测试集载入失败：%s", ex)

        ctx = TrainContext(
            config=self._config, spec=spec, storage=self._storage, work=self._work,
            base_src=base_src, texts=texts, records=records, eval_texts=eval_texts,
            test_texts=test_texts,
            progress=self._progress, log=self._log, cancel=self._cancel,
            save_event=self._save_event, save_and_exit=self._save_and_exit,
            save_exit_file=self._save_exit_file, freeze_event=self._freeze_event,
            control_file=self._control_file, hp_override_file=self._hp_override_file,
            qos_preempt=self._qos_preempt,
            checkpoint=self._ckpt, checkpoint_report=self._checkpoint_report,
            sampling_info=self._sampling_info, eval_info=self._eval_info,
            main_process=self._main_process, deepspeed=self._deepspeed,
        )
        # 检查点等控制落盘依赖 bucket/base_prefix（共享设置，避免各策略重复解析）
        ctx.bucket, ctx.base_prefix = MinioStorage.parse_uri(spec.outputUri)
        resume_from = getattr(spec, "resumeFrom", None)
        if resume_from:
            from model_trainer.training.checkpoint import resolve_resume  # noqa: PLC0415

            ctx.resume_dir = resolve_resume(self._storage, ctx.bucket, ctx.base_prefix,
                                            resume_from, self._work / "resume")
            if ctx.resume_dir is None:
                raise ValueError(f"检查点恢复失败（不存在或校验不通过）: {resume_from}")
            self._log(f"检查点已恢复 dir={ctx.resume_dir}")
        return strategy.train(ctx)

    # ---- 兼容旧内部接口（单测/旧调用） ----
    def _prepare_base(self, spec: Any) -> str:
        """兼容：基模准备（经注册表 ModelLoader）。"""
        load_builtin()
        return registry_get(MODEL_LOADER, self._model_loader).prepare(
            uri=spec.baseModelUri, storage=self._storage, work=self._work)

    def _prepare_texts(self, spec: Any) -> list[str]:
        """兼容：数据集加载与采样（经注册表 DatasetLoader）。"""
        load_builtin()
        texts, info = registry_get(DATASET_LOADER, self._dataset_loader).load(
            uri=spec.datasetUri, storage=self._storage, work=self._work,
            sampling=self._sampling, max_samples=self._max_samples,
            stream_threshold=self._stream_threshold)
        self._sampling_info = info
        return texts

    def _load_rows(self, uri: str) -> list[dict[str, Any]]:
        """兼容：按 URI 载入数据集行（不做采样）。"""
        load_builtin()
        return registry_get(DATASET_LOADER, self._dataset_loader).load_rows(
            uri=uri, storage=self._storage, work=self._work)
