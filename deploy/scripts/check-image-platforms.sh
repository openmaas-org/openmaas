#!/usr/bin/env bash
# 校验镜像平台的“架构维度”一致性（命名与平台匹配）：
#   1) 多架构（>=2 平台）：tag 不应带架构后缀
#   2) 单架构 arm64：tag 必须带 -arm64 后缀
#   3) 单架构 amd64：tag 可省略后缀，但不得带 -arm64
#   4) vendor=cpu 不得是品牌（intel/amd/nvidia/huawei）
# 用法：bash deploy/scripts/check-image-platforms.sh
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
DIR="$ROOT/deploy/images/spec-templates"
status=0

python3 - "$DIR" <<'PY' || status=$?
import json, os, sys
d = sys.argv[1]
brands = {"intel", "amd", "nvidia", "huawei"}
bad = []
for f in sorted(os.listdir(d)):
    if not f.endswith(".json"):
        continue
    try:
        doc = json.load(open(os.path.join(d, f)))
    except Exception:
        continue
    spec = doc.get("spec", {})
    inner = spec.get("spec", spec)
    platforms = inner.get("platforms") or []
    tag = (inner.get("output") or {}).get("tag", "")
    vendor = (inner.get("vendor") or "").lower()
    archs = [p.split("/")[-1] for p in platforms]
    if vendor == "cpu" and vendor in brands:
        bad.append(f"{f}: vendor=cpu 不得为品牌")
    if len(archs) >= 2:
        if tag.endswith("-amd64") or tag.endswith("-arm64"):
            bad.append(f"{f}: 多架构 tag 不应带架构后缀 ({tag})")
    elif archs == ["arm64"]:
        if "-arm64" not in tag:
            bad.append(f"{f}: 单架构 arm64 tag 必须带 -arm64 ({tag})")
    elif archs == ["amd64"]:
        if tag.endswith("-arm64"):
            bad.append(f"{f}: 单架构 amd64 tag 不应带 -arm64 ({tag})")
if bad:
    print("[check-image-platforms] 不合规：", file=sys.stderr)
    for b in bad:
        print("  - " + b, file=sys.stderr)
    sys.exit(1)
print("[check-image-platforms] OK")
PY
exit "$status"
