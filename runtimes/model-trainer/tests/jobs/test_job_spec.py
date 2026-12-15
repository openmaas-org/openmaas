# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""容器化一次性作业 spec：验证/测试集 URI 透传。"""

from model_trainer.jobs.spec import build_job_spec


def test_includes_validation_and_test_uris():
    spec = build_job_spec(
        model_uri="s3://m/base", dataset_uri="s3://d/train", output_uri="s3://o/run",
        hyperparams={"epochs": 1}, validation_uri="s3://d/val", test_uri="s3://d/test",
    )
    assert spec["validationUri"] == "s3://d/val"
    assert spec["testUri"] == "s3://d/test"
    assert spec["baseModelUri"] == "s3://m/base"
    assert spec["datasetUri"] == "s3://d/train"
    assert spec["hyperparams"] == {"epochs": 1}


def test_omits_uris_when_blank():
    spec = build_job_spec(model_uri="s3://m", dataset_uri="s3://d", output_uri="s3://o")
    assert "validationUri" not in spec
    assert "testUri" not in spec
    assert spec["backend"] is None
    assert spec["resumeFrom"] is None
