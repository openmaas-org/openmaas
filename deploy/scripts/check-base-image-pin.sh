#!/usr/bin/env bash
# 基础镜像钉扎守卫：规格模板必须固定 digest，且 local 底座禁止移动 tag。
#   1) 所有 spec-templates/*.json 必须含非空 baseImageDigest；
#   2) baseImageOrigin=local 时，baseImage 不得使用移动 tag（latest/nightly/dev/main/master/edge/…）；
#      digest 引用（repo@sha256:…）或版本 tag（如 python:3.12-slim）允许。
# 目的：避免移动 tag 解析漂移/上游不可达导致构建挂起（2026-10-17 AMD 事故）。
#
# 用法：bash deploy/scripts/check-base-image-pin.sh
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
export MAAS_ROOT="$ROOT"

python3 - <<'PY'
import glob
import json
import os
import sys

root = os.environ["MAAS_ROOT"]
var_tags = {"latest", "nightly", "dev", "main", "master", "edge", "unstable", "canary"}
# 示例/引导模板（非生产 flavor）：允许未固定 digest；内联 Dockerfile 规格底座写在 inline 中
sample_allow = {"10-minimal.json", "20-cpu-inference.json", "30-typical-rocm.json", "40-cuda-training.json"}
status = 0


def moving_tag(ref: str) -> str | None:
    """返回移动 tag（无则 None）。"""
    last = ref.rsplit("/", 1)[-1]
    if "@sha256:" in last:
        return None
    if ":" not in last:
        return "latest"
    tag = last.split(":", 1)[1]
    return tag if tag.lower() in var_tags else None


files = sorted(glob.glob(os.path.join(root, "deploy", "images", "spec-templates", "*.json")))
if not files:
    print("[check-base-image-pin] 未找到规格模板", file=sys.stderr)
    sys.exit(1)

for path in files:
    name = os.path.basename(path)
    try:
        doc = json.load(open(path, encoding="utf-8"))
    except Exception as ex:  # noqa: BLE001
        print(f"[check-base-image-pin] {name} 解析失败: {ex}", file=sys.stderr)
        status = 1
        continue
    spec = doc.get("spec") or {}
    inner = spec.get("spec") if isinstance(spec.get("spec"), dict) else spec
    digest = str(inner.get("baseImageDigest") or "").strip()
    base = str(inner.get("baseImage") or "").strip()
    origin = str(inner.get("baseImageOrigin") or "").strip().lower()
    inline_dockerfile = bool(((inner.get("build") or {}).get("dockerfile")) or ((inner.get("build") or {}).get("inline")))
    if not base or name in sample_allow or inline_dockerfile:
        print(f"[check-base-image-pin] 跳过 {name}（示例模板/内联底座/无 baseImage）")
        continue
    if not digest:
        print(f"[check-base-image-pin] {name} 缺少 baseImageDigest（必须固定）", file=sys.stderr)
        status = 1
    if origin == "local":
        tag = moving_tag(base)
        if tag:
            print(f"[check-base-image-pin] {name} local 底座使用移动 tag '{tag}'：{base}"
                  f"（请改用 repo@sha256:… 或版本 tag）", file=sys.stderr)
            status = 1

if status == 0:
    print(f"[check-base-image-pin] OK（{len(files)} 个规格：digest 固定 + 无移动 tag）")
sys.exit(status)
PY
