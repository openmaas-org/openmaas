# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""元数据提取：架构 / 量化 / 许可（不加载权重）。"""

from __future__ import annotations

import json
import re
import struct

from model_scanner.variants import VariantFiles

# GGUF general.file_type → 量化名（llama.cpp LLAMA_FTYPE 枚举）
_GGUF_FTYPE: dict[int, str] = {
    0: "F32", 1: "F16", 2: "Q4_0", 3: "Q4_1", 7: "Q8_0", 8: "Q5_0", 9: "Q5_1",
    10: "Q2_K", 11: "Q3_K_S", 12: "Q3_K_M", 13: "Q3_K_L", 14: "Q4_K_S", 15: "Q4_K_M",
    16: "Q5_K_S", 17: "Q5_K_M", 18: "Q6_K", 19: "IQ2_XXS", 20: "IQ2_XS", 21: "IQ3_XXS",
    22: "IQ1_S", 23: "IQ4_NL", 24: "IQ3_S", 25: "IQ2_S", 26: "IQ4_XS", 27: "I8", 28: "I16",
    29: "I32", 30: "I64", 31: "F64", 32: "BF16",
}

_LICENSE_FILE_NAMES = ("LICENSE", "LICENSE.txt", "LICENSE.md", "NOTICE")
_FRONT_MATTER_RE = re.compile(r"^---\s*\n(.*?)\n---", re.DOTALL)
_LICENSE_KEYS = ("license", "license_name", "license_link")

_MATCH_TYPES = (
    ("apache", ("apache",)),
    ("mit", ("mit",)),
    ("bsd", ("bsd",)),
    ("gpl", ("gpl",)),
    ("cc-by-nc", ("cc-by-nc", "cc by-nc", "non-commercial", "noncommercial")),
    ("cc-by", ("cc-by", "cc by")),
    ("llama-community", ("llama", "meta-llama")),
    ("openrail", ("openrail",)),
    ("gemma", ("gemma",)),
    ("qwen", ("qwen", "tongyi")),
)


def read_small_json(storage, bucket: str, key: str, settings) -> dict | None:
    """读取小型 JSON 文件（config/tokenizer 等）。"""
    try:
        raw = storage.get_bytes(bucket, key, 0, settings.metadata_max_bytes)
        return json.loads(raw)
    except Exception:  # noqa: BLE001 - 缺失/非法
        return None


def extract_metadata(storage, bucket: str, vf: VariantFiles, settings) -> tuple[dict, dict, dict]:
    """提取 (architecture, quantization, metaExtra)。"""
    config = read_small_json(storage, bucket, vf.prefix + "config.json", settings) \
        or read_small_json(storage, bucket, vf.root_prefix + "config.json", settings) or {}

    arch = {
        "arch": _first_arch(config),
        "params": _int(config.get("num_parameters")),
        "hiddenSize": _int(config.get("hidden_size") or config.get("n_embd")
                           or config.get("d_model")),
        "layers": _int(config.get("num_hidden_layers") or config.get("n_layer")
                       or config.get("num_layers")),
        "heads": _int(config.get("num_attention_heads") or config.get("n_head")),
        "vocabSize": _int(config.get("vocab_size")),
        "ctxLen": _int(config.get("max_position_embeddings") or config.get("n_positions")
                       or config.get("seq_length")),
        "moe": _moe(config),
    }

    quant = _quantization(config)
    meta = {"configPresent": bool(config)}

    gguf_key = _active_weight(vf, ".gguf")
    if gguf_key:
        gmeta = _gguf_meta(storage, bucket, gguf_key, settings)
        ftype = _int(gmeta.get("general.file_type"))
        name = _GGUF_FTYPE.get(ftype) if ftype is not None else None
        if name:
            quant["ggufType"] = name
            if quant["precision"] is None:
                quant["precision"] = name
            if quant["algorithm"] is None:
                quant["algorithm"] = "llama.cpp"
        if gmeta.get("general.name"):
            meta["ggufName"] = str(gmeta["general.name"])[:200]

    if quant["precision"] is None:
        st_key = _active_weight(vf, ".safetensors")
        if st_key:
            dtype = _safetensors_dtype(storage, bucket, st_key, settings)
            if dtype:
                quant["precision"] = dtype
                meta["tensorDtype"] = dtype

    _merge_quantize_config(quant, read_small_json(
        storage, bucket, vf.prefix + "quantize_config.json", settings)
        or read_small_json(storage, bucket, vf.root_prefix + "quantize_config.json", settings))
    return arch, quant, meta


def extract_license(storage, bucket: str, vf: VariantFiles, settings) -> dict:
    """提取许可信息（P0：有声明=pass，无声明=warn，不做 block）。"""
    declared: str | None = None
    source: str | None = None

    readme = _read_text(storage, bucket, vf.root_prefix + "README.md", settings)
    if readme:
        fm = _FRONT_MATTER_RE.search(readme)
        if fm:
            for line in fm.group(1).splitlines():
                for key in _LICENSE_KEYS:
                    if line.lower().startswith(key + ":"):
                        value = line.split(":", 1)[1].strip().strip("'\"")
                        if value:
                            declared, source = value, "readme"
                            break
                if declared:
                    break

    if not declared:
        for name in _LICENSE_FILE_NAMES:
            text = _read_text(storage, bucket, vf.root_prefix + name, settings, limit=500)
            if text:
                declared, source = _first_line(text), "license_file"
                break

    if not declared:
        config = read_small_json(storage, bucket, vf.root_prefix + "config.json", settings) or {}
        clue = config.get("license") or config.get("license_name")
        if clue:
            declared, source = str(clue)[:200], "config"

    if declared:
        return {"declared": declared, "matchType": _match_type(declared),
                "status": "pass", "evidence": declared[:500], "source": source}
    return {"declared": None, "matchType": "unknown", "status": "warn",
            "evidence": "未在 README/LICENSE 中发现许可声明", "source": "none"}


def _read_text(storage, bucket: str, key: str, settings, limit: int | None = None) -> str | None:
    try:
        length = min(limit or settings.metadata_max_bytes, settings.metadata_max_bytes)
        raw = storage.get_bytes(bucket, key, 0, length)
        return raw.decode("utf-8", errors="replace")
    except Exception:  # noqa: BLE001
        return None


def _first_line(text: str) -> str:
    for line in text.splitlines():
        stripped = line.strip()
        if stripped:
            return stripped[:200]
    return ""


def _first_arch(config: dict) -> str | None:
    arches = config.get("architectures")
    if isinstance(arches, list) and arches:
        return str(arches[0])
    for key in ("model_type", "model_name", "_name_or_path"):
        value = config.get(key)
        if value:
            return str(value).split("/")[-1]
    return None


def _moe(config: dict) -> dict | None:
    experts = config.get("num_experts") or config.get("num_local_experts")
    if not experts:
        return None
    return {"numExperts": _int(experts),
            "expertsPerToken": _int(config.get("num_experts_per_tok")),
            "moeLayerFreq": _int(config.get("moe_layer_freq"))}


def _quantization(config: dict) -> dict:
    quant: dict = {"precision": None, "algorithm": None, "groupSize": None, "bits": None,
                   "sym": None, "descAct": None, "ggufType": None, "opset": None}
    dtype = config.get("torch_dtype") or config.get("dtype")
    if dtype:
        quant["precision"] = str(dtype).replace("torch.", "")
    qc = config.get("quantization_config")
    if isinstance(qc, dict):
        quant["algorithm"] = qc.get("quant_method") or qc.get("quantization_method")
        quant["bits"] = _int(qc.get("bits") or qc.get("w_bit"))
        quant["groupSize"] = _int(qc.get("group_size") or qc.get("q_group_size"))
        quant["sym"] = _bool(qc.get("sym"))
        quant["descAct"] = _bool(qc.get("desc_act"))
        if quant["precision"] is None and quant["bits"]:
            quant["precision"] = f"int{quant['bits']}"
    if quant["precision"] is None and config.get("_quantization_method"):
        quant["algorithm"] = config.get("_quantization_method")
    return quant


def _active_weight(vf: VariantFiles, suffix: str) -> str | None:
    """返回变体内首个匹配后缀的权重完整键（用于读取头部元数据）。"""
    for rel in sorted(vf.weights):
        if rel.lower().endswith(suffix):
            return vf.prefix + rel
    return None


def _read_prefix(storage, bucket: str, key: str, n: int) -> bytes | None:
    try:
        return storage.get_bytes(bucket, key, 0, n)
    except Exception:  # noqa: BLE001
        return None


def _safetensors_dtype(storage, bucket: str, key: str, settings) -> str | None:
    """读取 safetensors 头部 JSON，汇总张量 dtype → 主精度（F16/BF16/I8…）。"""
    head8 = _read_prefix(storage, bucket, key, 8)
    if not head8 or len(head8) < 8:
        return None
    hlen = struct.unpack("<Q", head8)[0]
    if hlen <= 0 or hlen > settings.metadata_max_bytes:
        return None
    block = _read_prefix(storage, bucket, key, 8 + hlen)
    if not block or len(block) < 8 + hlen:
        return None
    try:
        hdr = json.loads(block[8:8 + hlen])
    except Exception:  # noqa: BLE001
        return None
    counts: dict[str, int] = {}
    for value in hdr.values():
        if isinstance(value, dict) and value.get("dtype"):
            dtype = str(value["dtype"])
            counts[dtype] = counts.get(dtype, 0) + 1
    if not counts:
        return None
    return max(counts, key=lambda k: counts[k])


def _gguf_meta(storage, bucket: str, key: str, settings) -> dict:
    """解析 GGUF 头部元数据（general.file_type / general.name），失败返回 {}。"""
    raw = _read_prefix(storage, bucket, key, settings.metadata_max_bytes)
    try:
        return _parse_gguf(raw or b"")
    except Exception:  # noqa: BLE001
        return {}


def _parse_gguf(raw: bytes) -> dict:
    """按键定位解析 GGUF 关键元数据（避免顺序解析遇到 token 大数组被截断而失败）。"""
    if len(raw) < 24 or raw[:4] != b"GGUF":
        return {}
    out: dict = {}
    key = b"general.file_type"
    pos = raw.find(key)
    if pos != -1:
        p = pos + len(key)
        try:
            vtype = struct.unpack_from("<I", raw, p)[0]
            if vtype == 4:
                out["general.file_type"] = struct.unpack_from("<I", raw, p + 4)[0]
            elif vtype in (5, 10):
                out["general.file_type"] = struct.unpack_from("<I", raw, p + 4)[0]
        except struct.error:
            pass
    key = b"general.name"
    pos = raw.find(key)
    if pos != -1:
        p = pos + len(key)
        try:
            vtype = struct.unpack_from("<I", raw, p)[0]
            if vtype == 8:
                n = struct.unpack_from("<Q", raw, p + 4)[0]
                out["general.name"] = raw[p + 12:p + 12 + n].decode("utf-8", "replace")
        except struct.error:
            pass
    return out


def _merge_quantize_config(quant: dict, qc) -> None:
    """将 AWQ/GPTQ quantize_config.json 合并进量化字段（仅补空缺）。"""
    if not isinstance(qc, dict):
        return
    if quant["algorithm"] is None:
        quant["algorithm"] = qc.get("quant_method") or qc.get("method")
    if quant["bits"] is None:
        quant["bits"] = _int(qc.get("bits") or qc.get("w_bit"))
    if quant["groupSize"] is None:
        quant["groupSize"] = _int(qc.get("group_size"))
    if quant["descAct"] is None:
        quant["descAct"] = _bool(qc.get("desc_act"))
    if quant["sym"] is None and qc.get("zero_point") is not None:
        quant["sym"] = not bool(qc.get("zero_point"))
    if quant["precision"] is None and quant["bits"]:
        quant["precision"] = f"int{quant['bits']}"


def _match_type(declared: str) -> str:
    lower = declared.lower()
    for name, keys in _MATCH_TYPES:
        if any(k in lower for k in keys):
            return name
    return "custom"


def _int(value) -> int | None:
    try:
        return int(value) if value is not None else None
    except (TypeError, ValueError):
        return None


def _bool(value) -> bool | None:
    if value is None:
        return None
    if isinstance(value, bool):
        return value
    return str(value).lower() in ("1", "true", "yes")
