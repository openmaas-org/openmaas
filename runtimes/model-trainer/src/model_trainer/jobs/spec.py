"""作业 spec 组装（纯函数，便于单测；不依赖训练框架）。

容器化一次性作业（job.py）与控制面 trainSpec 字段保持对齐：验证/测试集 URI
（validationUri/testUri）在此透传，供 LoRATrainer 加载验证集与后续评测。
"""

from __future__ import annotations

from typing import Any


def build_job_spec(*, model_uri: str, dataset_uri: str, output_uri: str,
                   method: str = "lora", backend: str = "", precision: str = "",
                   hyperparams: dict[str, Any] | None = None, resume_from: str = "",
                   validation_uri: str = "", test_uri: str = "") -> dict[str, Any]:
    """组装 trainSpec 字典（缺省字段归一化为 None，验证/测试集仅非空时携带）。"""
    spec: dict[str, Any] = {
        "baseModelUri": model_uri,
        "datasetUri": dataset_uri,
        "outputUri": output_uri,
        "method": method,
        "backend": backend or None,
        "precision": precision or None,
        "hyperparams": hyperparams or {},
        "resumeFrom": resume_from or None,
    }
    if validation_uri:
        spec["validationUri"] = validation_uri
    if test_uri:
        spec["testUri"] = test_uri
    return spec
