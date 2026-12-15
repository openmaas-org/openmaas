# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""GPTQ / AWQ W4A16 量化与 SparseGPT 剪枝子进程（llm-compressor）。

由 handler 以独立进程调用，便于取消/日志/超时；输出 compressed-tensors safetensors。
"""

from __future__ import annotations

import argparse
import gzip
import os
import shutil
from pathlib import Path

# 必须在导入 llmcompressor/compressed_tensors 前设置；AMD Triton fused kernel 不兼容。
os.environ.setdefault("LLMCOMPRESSOR_DISABLE_GPTQ_TRITON", "1")
os.environ.setdefault("TOKENIZERS_PARALLELISM", "false")


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--method", choices=["gptq", "awq", "prune"], default="gptq")
    parser.add_argument("--model", required=True)
    parser.add_argument("--calib", required=True)
    parser.add_argument("--output", required=True)
    parser.add_argument("--samples", type=int, default=32)
    parser.add_argument("--seq-len", type=int, default=512)
    parser.add_argument("--sparsity", type=float, default=0.5)
    parser.add_argument("--mask-structure", default="2:4")
    parser.add_argument("--dampening", type=float, default=0.01)
    parser.add_argument("--device-map", default="auto", choices=["auto", "cpu", "balanced"])
    parser.add_argument("--low-cpu-mem", action=argparse.BooleanOptionalAction, default=True)
    args = parser.parse_args()

    import compressed_tensors.utils.triton as ct_triton
    ct_triton.HAS_TRITON = False

    from datasets import load_dataset
    from llmcompressor import oneshot
    from llmcompressor.modifiers.pruning import SparseGPTModifier
    from llmcompressor.modifiers.quantization import GPTQModifier, QuantizationModifier
    from transformers import AutoModelForCausalLM, AutoTokenizer

    calib_files = _calib_files(Path(args.calib))
    if not calib_files:
        raise RuntimeError(f"no calibration file under: {args.calib}")
    name = calib_files[0].name.lower()
    if name.endswith((".jsonl", ".json")):
        loader = "json"
    elif name.endswith(".parquet"):
        loader = "parquet"
    elif name.endswith(".csv"):
        loader = "csv"
    else:
        raise RuntimeError(f"unsupported calibration format: {calib_files[0].name}")
    dataset = load_dataset(loader, data_files=[str(p) for p in calib_files], split="train")
    dataset = dataset.map(lambda row: {"text": _text_of(row)}).filter(
        lambda row: bool(row.get("text")))

    model = AutoModelForCausalLM.from_pretrained(
        args.model, torch_dtype="auto", device_map=args.device_map,
        low_cpu_mem_usage=args.low_cpu_mem, use_safetensors=True,
        local_files_only=True)
    tokenizer = AutoTokenizer.from_pretrained(args.model, local_files_only=True)
    if args.method == "awq":
        from llmcompressor.modifiers.transform.awq import AWQModifier
        recipe = [AWQModifier(), QuantizationModifier(
            targets="Linear", scheme="W4A16", ignore=["lm_head"])]
    elif args.method == "prune":
        recipe = SparseGPTModifier(sparsity=args.sparsity,
                                   mask_structure=args.mask_structure,
                                   targets=["Linear"], ignore=["re:.*lm_head"])
    else:
        recipe = GPTQModifier(targets="Linear", scheme="W4A16", ignore=["lm_head"],
                              dampening_frac=args.dampening)
    oneshot(model=model, dataset=dataset, recipe=recipe, max_seq_length=args.seq_len,
            num_calibration_samples=min(args.samples, len(dataset)))
    model.save_pretrained(args.output, save_compressed=args.method != "prune")
    tokenizer.save_pretrained(args.output)
    _restore_source_tokenizer(Path(args.model), Path(args.output))


_TOKENIZER_FILES = (
    "tokenizer.json", "tokenizer_config.json", "special_tokens_map.json",
    "added_tokens.json", "vocab.json", "merges.txt", "chat_template.jinja",
    "tokenizer.model", "spiece.model",
)


def _restore_source_tokenizer(source: Path, output: Path) -> None:
    """用源模型 tokenizer 覆盖 save_pretrained 生成版本。

    transformers 重新序列化 tokenizer 时会写入 ``extra_special_tokens`` 列表，
    当前 llama.cpp converter 加载该配置会失败；源 tokenizer 文件已验证可用。
    """
    for name in _TOKENIZER_FILES:
        src = source / name
        if src.is_file():
            shutil.copy2(src, output / name)


def _calib_files(root: Path) -> list[Path]:
    """返回可读校准文件；``.jsonl.gz``/``.json.gz`` 会先解压为同名无 ``.gz`` 文件。"""
    if root.is_file():
        return [_prepare_calibration_file(root)]
    for ext in (".jsonl", ".parquet", ".csv", ".json"):
        files = [p for p in root.rglob("*")
                 if p.suffix.lower() == ext and not p.name.startswith("_")]
        if files:
            return sorted(files)
    gz_files = [p for p in root.rglob("*")
                if p.name.lower().endswith((".jsonl.gz", ".json.gz"))
                and not p.name.startswith("_")]
    return sorted(_prepare_calibration_file(p) for p in gz_files)


def _prepare_calibration_file(path: Path) -> Path:
    """将 gzip 压缩的 JSON/JSONL 解压到同目录；已存在解压文件时直接复用。"""
    if not path.name.lower().endswith((".jsonl.gz", ".json.gz")):
        return path
    target = path.with_suffix("")
    if target.is_file() and target.stat().st_size > 0:
        return target
    with gzip.open(path, "rb") as src, target.open("wb") as dst:
        shutil.copyfileobj(src, dst)
    return target


def _text_of(row: dict) -> str:
    for key in ("text", "content", "prompt"):
        value = row.get(key)
        if isinstance(value, str) and value.strip():
            return value
    if isinstance(row.get("instruction"), str):
        parts = [row.get("instruction"), row.get("input"), row.get("output")]
        merged = "\n".join(part.strip() for part in parts
                            if isinstance(part, str) and part.strip())
        if merged:
            return merged
    for key, value in row.items():
        if isinstance(value, str) and value.strip():
            return value
    return ""


if __name__ == "__main__":
    main()
