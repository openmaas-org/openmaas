# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""变体识别：从对象列表推导变体边界（default / 子目录变体）。

规则（见规划 §4.1，P2.3 增强）：
- 权重文件直接位于根前缀 → 单一变体 ``default``（多个 GGUF 各自独立成变体）；
- 子目录内含权重文件 → 按目录分组一个变体（目录路径规范化，``/``→``-``）；
- 嵌套目录递归深度上限 2 层（更深的目录并入第 2 层）；
- 同一目录内多个 GGUF（各自独立模型）→ 各自独立成变体；
- 根级 tokenizer/config/README/LICENSE 视为共享文件，归属所有变体。
"""

from __future__ import annotations

import re
from collections.abc import Callable
from dataclasses import dataclass, field

# 文件头魔数 → 格式标签（后缀缺失/可疑/.bin 时以魔数为准）
FILE_MAGIC_SIGNATURES: dict[bytes, str] = {
    b"GGUF": "gguf",
    b"SAFE": "safetensors",
    b"PK\x03\x04": "bin",           # zip 容器（PyTorch 旧格式 .bin/.pth）
    b"\x1f\x8b": "gzip",            # gzip 压缩
    b"\x28\xb5\x2f\xfd": "zstd",    # zstandard 压缩
}

# 判定为（可能）模型权重的格式（含魔数识别结果）
MODEL_FORMATS: frozenset[str] = frozenset(
    {"safetensors", "gguf", "onnx", "mlx", "bin", "pt", "pickle"})

# 后缀不可靠、需读魔数判定的扩展名
_AMBIGUOUS_EXTENSIONS = (".bin", ".pt", ".pth", ".ckpt", ".msgpack", ".mlmodel")


def format_of_magic(header: bytes) -> str | None:
    """按文件头魔数判定格式（未知返回 None）。"""
    if not header:
        return None
    for sig, fmt in FILE_MAGIC_SIGNATURES.items():
        if header.startswith(sig):
            return fmt
    if header[0] == 0x80 and len(header) > 1 and 2 <= header[1] <= 5:
        return "pickle"  # Python pickle PROTO 2..5
    return None


def resolve_format(path: str, header: bytes | None = None) -> str:
    """优先魔数、其次后缀的格式判定。"""
    if header:
        fmt = format_of_magic(header)
        if fmt:
            return fmt
    return format_of(path)


def needs_magic(path: str) -> bool:
    """后缀不可靠（.bin/.pt/.pth/无后缀等），需读魔数判定。"""
    lower = path.lower()
    return not lower.endswith((".safetensors", ".gguf", ".onnx")) and (
        lower.endswith(_AMBIGUOUS_EXTENSIONS) or "." not in lower.rsplit("/", 1)[-1])


# 权重文件扩展名 → 格式标签
WEIGHT_FORMATS: dict[str, str] = {
    ".safetensors": "safetensors",
    ".bin": "bin",
    ".pt": "pt",
    ".pth": "pt",
    ".ckpt": "pt",
    ".gguf": "gguf",
    ".onnx": "onnx",
    ".h5": "other",
    ".mlmodel": "other",
    ".msgpack": "other",
}

# 共享/元数据文件（根级）特征
_SHARED_NAMES = {
    "config.json", "generation_config.json", "tokenizer.json", "tokenizer_config.json",
    "special_tokens_map.json", "added_tokens.json", "vocab.json", "vocab.txt", "merges.txt",
    "tokenizer.model", "README.md", "LICENSE", "LICENSE.txt", "LICENSE.md", "NOTICE",
    "model.safetensors.index.json", "pytorch_model.bin.index.json", "quantize_config.json",
    "configuration.json",
}

_SANITIZE = re.compile(r"[^a-z0-9._-]+")

# 组件名启发式词典（管线子组件，非独立可部署）
COMPONENT_NAMES = {
    "vae", "transformer", "unet", "text_encoder", "text_encoder_2", "text_encoder_3",
    "tokenizer", "tokenizer_2", "tokenizer_3", "scheduler", "safety_checker",
    "feature_extractor", "image_encoder", "image_processor", "controlnet", "text_model",
    "vision_model", "text_projection", "visual_projection", "connector", "prior",
    "vocoder", "decoder", "encoder", "clip", "clip_vision", "text_encoder_roberta",
}

# 分片命名：model-00001-of-00048.safetensors → 基名 model
_SHARD_RE = re.compile(r"^(.+?)-\d+-of-\d+(\.[^.]+)$", re.IGNORECASE)


def _stem(name: str) -> str:
    """去除权重扩展名。"""
    lower = name.lower()
    for ext in WEIGHT_FORMATS:
        if lower.endswith(ext):
            return name[:len(name) - len(ext)]
    return name


def _unit_seed(name: str) -> str:
    """最小部署单位的命名种子：分片取基名，否则取去扩展名文件名。"""
    match = _SHARD_RE.match(name)
    return match.group(1) if match else _stem(name)


@dataclass
class VariantFiles:
    """单个变体的文件集合。"""

    variant: str                      # 规范化变体名
    prefix: str                       # 变体对象前缀（含尾部 /）
    root_prefix: str = ""             # 扫描根前缀（共享文件所在，含尾部 /）
    files: list[str] = field(default_factory=list)      # 变体自有文件（相对变体前缀）
    weights: list[str] = field(default_factory=list)    # 权重文件（相对变体前缀）
    shared: list[str] = field(default_factory=list)     # 根级共享文件（相对扫描根）
    role: str = "model"               # 角色：model（可独立部署）/ component（管线子组件）
    role_source: str = "default"      # 角色来源：default/pipeline/heuristic


def normalize_variant(name: str) -> str:
    """规范化变体名以匹配 schema 的 ``^[a-z0-9._-]+$``。"""
    value = _SANITIZE.sub("-", name.strip().lower()).strip("-._")
    return value or "default"


def format_of(path: str) -> str:
    """按扩展名返回格式标签。"""
    lower = path.lower()
    for ext, fmt in WEIGHT_FORMATS.items():
        if lower.endswith(ext):
            return fmt
    if lower.endswith((".json", ".jsonl")):
        return "json"
    if lower.endswith((".txt", ".md")):
        return "txt"
    return "other"


def is_weight(path: str) -> bool:
    """是否为权重文件。"""
    return any(path.lower().endswith(ext) for ext in WEIGHT_FORMATS)


def is_shared(path: str) -> bool:
    """是否为根级共享/元数据文件。"""
    name = path.rsplit("/", 1)[-1]
    return name in _SHARED_NAMES or name.startswith("tokenizer") or name.startswith("vocab")


def identify_variants(storage_prefix: str, keys: list[str],
                      magic_of: Callable[[str], str | None] | None = None,
                      read_json: Callable[[str], dict | None] | None = None) -> list[VariantFiles]:
    """从对象键列表推导变体集合（变体 = 最小可部署单位）。

    :param storage_prefix: 扫描根前缀 ``s3://bucket/prefix/``
    :param keys: 该前缀下的完整对象键列表
    :param magic_of: 可选；按相对路径返回魔数格式（用于后缀缺失文件的补充判定）
    :param read_json: 可选；按相对路径读取根级小 JSON（用于解析 ``*.index.json`` 分片）
    :return: 变体列表（至少一个；无权重文件时返回 ``default`` 以报告异常）
    """
    def _is_w(rel: str) -> bool:
        if is_weight(rel):
            return True
        return magic_of is not None and magic_of(rel) in MODEL_FORMATS

    def _is_gguf(rel: str) -> bool:
        return rel.lower().endswith(".gguf") or (magic_of is not None and magic_of(rel) == "gguf")

    _, root_key = _split_prefix(storage_prefix)
    shared: list[str] = []
    # 目录分组："" 表示根级；其余为相对目录（深度上限 2）
    groups: dict[str, dict] = {}
    order: list[str] = []

    def _group(d: str) -> dict:
        if d not in groups:
            groups[d] = {"prefix": root_key + (d + "/" if d else ""),
                         "files": [], "weights": []}
            order.append(d)
        return groups[d]

    for key in keys:
        rel = key[len(root_key):] if key.startswith(root_key) else key
        rel = rel.lstrip("/")
        if not rel:
            continue
        parts = rel.split("/")
        if len(parts) == 1:
            if _is_w(rel):
                _group("")["weights"].append(rel)
                _group("")["files"].append(rel)
            else:
                shared.append(rel)
            continue
        # 变体目录取前 2 层（过深目录并入第 2 层），其余为变体内的相对路径
        d = "/".join(parts[:-1][:2])
        relin = rel[len(d) + 1:]
        g = _group(d)
        g["files"].append(relin)
        if _is_w(rel):
            g["weights"].append(relin)

    result: list[VariantFiles] = []
    used: set[str] = set()

    def _unique(name: str) -> str:
        base, i = name, 1
        while name in used:
            name = f"{base}-{i}"
            i += 1
        used.add(name)
        return name

    # 角色判定输入：model_index.json 声明的管线组件
    pipeline_components: set[str] = set()
    if read_json is not None and "model_index.json" in shared:
        data = read_json("model_index.json") or {}
        if isinstance(data, dict):
            pipeline_components = {k for k in data if not k.startswith("_")}

    def _role_of(d: str) -> tuple[str, str]:
        last = d.split("/")[-1]
        if last in pipeline_components:
            return "component", "pipeline"
        if last in COMPONENT_NAMES:
            return "component", "heuristic"
        return "model", "default"

    def _emit_group(d: str, g: dict) -> None:
        """按目录生成变体：非 gguf 权重一组；gguf 多个则各自独立。"""
        role, role_source = _role_of(d)
        gguf = [w for w in g["weights"] if _is_gguf(w)]
        other = [w for w in g["weights"] if w not in gguf]
        if other:
            files = [f for f in g["files"] if f not in gguf]
            result.append(VariantFiles(variant=_unique(normalize_variant(d.replace("/", "-"))),
                                       prefix=g["prefix"], root_prefix=root_key,
                                       files=files, weights=other,
                                       role=role, role_source=role_source))
        if len(gguf) == 1 and not other:
            result.append(VariantFiles(variant=_unique(normalize_variant(d.replace("/", "-"))),
                                       prefix=g["prefix"], root_prefix=root_key,
                                       files=list(g["files"]), weights=gguf,
                                       role=role, role_source=role_source))
        elif gguf:
            for name_file in gguf:
                name = _gguf_variant_name(name_file) or normalize_variant(d.replace("/", "-"))
                result.append(VariantFiles(variant=_unique(name), prefix=g["prefix"],
                                           root_prefix=root_key,
                                           files=[name_file], weights=[name_file],
                                           role=role, role_source=role_source))

    if "" in groups and groups[""]["weights"]:
        # 根级权重按「最小可部署单位」分组：索引/分片合并，独立文件拆分；gguf 逐文件独立
        g = groups[""]
        gguf = [w for w in g["weights"] if _is_gguf(w)]
        other = [w for w in g["weights"] if w not in gguf]

        units: list[tuple[str, list[str]]] = []
        assigned: set[str] = set()
        # 1) *.index.json 优先：索引引用的分片合并为一个单位
        if read_json is not None and other:
            referenced: set[str] = set()
            for name in shared:
                if not name.endswith(".index.json"):
                    continue
                data = read_json(name) or {}
                wm = data.get("weight_map") if isinstance(data, dict) else None
                if isinstance(wm, dict):
                    referenced.update(v for v in wm.values() if isinstance(v, str))
            refs = [w for w in other if w in referenced]
            if refs:
                units.append((_unit_seed(refs[0]), refs))
                assigned.update(refs)
        # 2) 剩余：同基名分片合并；不同基名独立成单位
        buckets: dict[str, list[str]] = {}
        for w in other:
            if w in assigned:
                continue
            buckets.setdefault(_unit_seed(w), []).append(w)
        for seed, files in buckets.items():
            units.append((seed, files))

        multi = len(units) > 1
        for seed, files in units:
            name = normalize_variant(seed) if multi else "default"
            result.append(VariantFiles(variant=_unique(name), prefix=root_key,
                                       root_prefix=root_key,
                                       files=list(files), weights=list(files)))
        for name_file in gguf:
            name = _gguf_variant_name(name_file)
            result.append(VariantFiles(variant=_unique(name), prefix=root_key,
                                       root_prefix=root_key,
                                       files=[name_file], weights=[name_file]))
    for d in order:
        if d:
            _emit_group(d, groups[d])

    if not result:
        result.append(VariantFiles(variant="default", prefix=root_key, root_prefix=root_key,
                                   files=list(shared), weights=[]))
    for vf in result:
        vf.shared = list(shared)
    return result


_QUANT_SEARCH = re.compile(r"(iq\d[\w]*|q\d[\w]*|f16|fp16|bf16|f32|f64|\d+bit)", re.IGNORECASE)


def _gguf_variant_name(path: str) -> str:
    """从 GGUF 文件名推断变体名（如 model-Q4_K_M.gguf → q4_k_m）。"""
    stem = path.rsplit("/", 1)[-1]
    if stem.lower().endswith(".gguf"):
        stem = stem[:-5]
    match = _QUANT_SEARCH.search(stem)
    if match:
        return normalize_variant(match.group(1))
    return normalize_variant(stem)


def _split_prefix(storage_prefix: str) -> tuple[str, str]:
    """拆分 ``s3://bucket/key/`` 为 (bucket, key)。"""
    if not storage_prefix.startswith("s3://"):
        raise ValueError(f"unsupported storagePrefix: {storage_prefix}")
    rest = storage_prefix[len("s3://"):]
    bucket, _, key = rest.partition("/")
    return bucket, key
