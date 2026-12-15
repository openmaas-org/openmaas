# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""纯 Python BM25 倒排索引：构建与检索。"""

from __future__ import annotations

import json
import math
import re

_TOKEN_RE = re.compile(r"[0-9a-zA-Z\u4e00-\u9fff]+")
DEFAULT_K1 = 1.5
DEFAULT_B = 0.75


def tokenize(text: str) -> list[str]:
    """分词：小写字母/数字/中文连续片段。"""
    return [t.lower() for t in _TOKEN_RE.findall(text or "")]


def extract_text(obj: dict, text_fields: list[str] | None) -> str:
    """从记录中提取可索引文本。"""
    if text_fields:
        return " ".join(str(obj.get(f, "")) for f in text_fields)
    return " ".join(str(v) for v in obj.values() if isinstance(v, (str, int, float)))


def docs_from_lines(fmt: str, lines: list[str], text_fields: list[str] | None) -> list[str]:
    """把行转为可索引文本。"""
    out: list[str] = []
    for line in lines:
        if fmt in ("jsonl", "json"):
            try:
                obj = json.loads(line)
            except Exception:  # noqa: BLE001
                continue
            if isinstance(obj, dict):
                out.append(extract_text(obj, text_fields))
        else:
            out.append(line)
    return out


def build_index(texts: list[str], max_doc_chars: int = 8000,
                k1: float = DEFAULT_K1, b: float = DEFAULT_B) -> dict:
    """构建 BM25 索引（文档 tf 内联，df/avgdl 全局）。"""
    docs = []
    df: dict[str, int] = {}
    total_len = 0
    for i, text in enumerate(texts):
        tokens = tokenize(text)
        tf: dict[str, int] = {}
        for tok in tokens:
            tf[tok] = tf.get(tok, 0) + 1
        for term in tf:
            df[term] = df.get(term, 0) + 1
        total_len += len(tokens)
        docs.append({"id": i, "len": len(tokens), "tf": tf,
                     "text": (text or "")[:max_doc_chars]})
    n = max(1, len(docs))
    return {"k1": k1, "b": b, "docCount": len(docs),
            "avgdl": (total_len / n) if docs else 0.0, "df": df, "docs": docs}


def search(index: dict, query: str, top_k: int = 10) -> list[dict]:
    """BM25 检索，返回 [{id, score, snippet}]。"""
    terms = tokenize(query)
    if not terms or not index.get("docs"):
        return []
    k1 = index.get("k1", DEFAULT_K1)
    b = index.get("b", DEFAULT_B)
    avgdl = index.get("avgdl") or 1.0
    df = index.get("df", {})
    n = max(1, index.get("docCount", 0))
    scores: dict[int, float] = {}
    for term in terms:
        term_df = df.get(term, 0)
        if term_df == 0:
            continue
        idf = math.log(1 + (n - term_df + 0.5) / (term_df + 0.5))
        for doc in index["docs"]:
            f = doc["tf"].get(term, 0)
            if not f:
                continue
            dl = doc["len"] or 1
            denom = f + k1 * (1 - b + b * dl / avgdl)
            scores[doc["id"]] = scores.get(doc["id"], 0.0) + idf * f * (k1 + 1) / denom
    ranked = sorted(scores.items(), key=lambda kv: -kv[1])[:max(1, top_k)]
    by_id = {d["id"]: d for d in index["docs"]}
    return [{"id": did, "score": round(score, 4),
             "snippet": (by_id.get(did, {}).get("text") or "")[:200]}
            for did, score in ranked]
