# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""变体识别单元测试。"""

from model_scanner.variants import format_of, identify_variants, normalize_variant


def test_default_variant_from_root_weights():
    keys = ["base-models/t/1/main/config.json", "base-models/t/1/main/model-00001-of-00002.safetensors",
            "base-models/t/1/main/model-00002-of-00002.safetensors", "base-models/t/1/main/README.md"]
    vs = identify_variants("s3://maas-models/base-models/t/1/main/", keys)
    assert [v.variant for v in vs] == ["default"]
    assert len(vs[0].weights) == 2
    assert "config.json" in vs[0].shared


def test_subdir_variants():
    prefix = "s3://b/p/"
    keys = ["p/config.json", "p/tokenizer.json",
            "p/fp16/model.safetensors", "p/gguf/model-q4_k_m.gguf"]
    vs = {v.variant: v for v in identify_variants(prefix, keys)}
    assert set(vs) == {"fp16", "gguf"}
    assert vs["fp16"].weights == ["model.safetensors"]
    assert vs["gguf"].weights == ["model-q4_k_m.gguf"]
    assert "config.json" in vs["fp16"].shared


def test_no_weights_returns_default():
    vs = identify_variants("s3://b/p/", ["p/README.md"])
    assert len(vs) == 1
    assert vs[0].variant == "default"
    assert vs[0].weights == []


def test_root_gguf_split_into_variants():
    prefix = "s3://b/p/"
    keys = ["p/config.json", "p/model-Q4_K_M.gguf", "p/model-Q8_0.gguf"]
    vs = {v.variant: v for v in identify_variants(prefix, keys)}
    assert set(vs) == {"q4_k_m", "q8_0"}
    assert vs["q4_k_m"].weights == ["model-Q4_K_M.gguf"]


def test_normalize_variant():
    assert normalize_variant("Q4_K_M") == "q4_k_m"
    assert normalize_variant("fp16/") == "fp16"
    assert normalize_variant("  ") == "default"


def test_format_of():
    assert format_of("a.SafeTensors") == "safetensors"
    assert format_of("x.gguf") == "gguf"
    assert format_of("config.json") == "json"
    assert format_of("README.md") == "txt"
    assert format_of("foo.bar") == "other"
