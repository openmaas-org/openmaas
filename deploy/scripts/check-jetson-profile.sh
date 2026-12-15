#!/usr/bin/env bash
# 校验 Jetson cuda-jetson profile 一致性（草案约束；入 CI）：
#   1) engines.yaml 中 cuda-jetson 镜像必须为单平台 linux/arm64（不得含 amd64）
#   2) 必须固定 digest（@sha256:<64hex>，占位为全零），不得使用通用 nvidia/cuda 基础
#   3) tag 不得为 latest
#   4) hardware-capability.schema.json 的 accelerator.platform 支持 l4t
#   5) profile 文档存在
#   6) trainers.yaml：cuda-jetson 镜像单平台 arm64、tag 带 -arm64、不得用通用 nvidia/cuda；versions.cuda-jetson 带 arm64
# 用法：bash deploy/scripts/check-jetson-profile.sh
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
python3 - "$ROOT" <<'PY'
import json, os, re, sys

root = sys.argv[1]
bad = []


def scan_blocks(path, key="cuda-jetson"):
    """按缩进解析指定后端块（6 空格键 + 8 空格字段），返回 (块数, [字段字典...])。"""
    lines = open(path, encoding="utf-8").read().splitlines()
    blocks, out, i = 0, [], 0
    while i < len(lines):
        if not re.match(r"^ {6}" + re.escape(key) + r":\s*$", lines[i]):
            i += 1
            continue
        blocks += 1
        fields, j = {}, i + 1
        while j < len(lines):
            ln = lines[j]
            if ln.strip() and not ln.startswith("        "):
                break
            fm = re.match(r"^\s+(image|platforms|source|license):\s*(.*)$", ln)
            if fm:
                fields[fm.group(1)] = fm.group(2).strip().strip('"').strip("'")
            j += 1
        out.append(fields)
        i = j
    return blocks, out


def tag_of(image):
    ref = image.split("@", 1)[0]
    return ref.rsplit(":", 1)[-1] if ":" in ref else ""


# 1) engines.yaml：cuda-jetson 后端（单平台 arm64 / digest 固定 / 非 latest / 非通用 nvidia-cuda）
eng = os.path.join(root, "deploy/engines/engines.yaml")
eng_blocks, eng_list = scan_blocks(eng)
for fields in eng_list:
    image = fields.get("image", "")
    platforms = fields.get("platforms", "").replace(" ", "")
    if "linux/amd64" in platforms:
        bad.append(f"engines.yaml cuda-jetson 不得包含 linux/amd64：{fields.get('platforms', '')}")
    if platforms not in ("[linux/arm64]", "[linux/arm64/v8]"):
        bad.append(f"engines.yaml cuda-jetson 必须单平台 arm64：{fields.get('platforms', '')}")
    if not re.search(r"@sha256:[a-f0-9]{64}$", image):
        bad.append(f"engines.yaml cuda-jetson 镜像必须固定 digest：{image}")
    if "nvidia/cuda" in image:
        bad.append(f"engines.yaml cuda-jetson 不得使用通用 nvidia/cuda 基础：{image}")
    if tag_of(image) == "latest":
        bad.append(f"engines.yaml cuda-jetson tag 不得为 latest：{image}")
if eng_blocks == 0:
    bad.append("engines.yaml 未发现 cuda-jetson 后端条目")

# 2) trainers.yaml：cuda-jetson 镜像（单平台 arm64 / tag 带 -arm64 / 非通用 nvidia-cuda）+ versions.cuda-jetson 带 arm64
trn = os.path.join(root, "deploy/trainers/trainers.yaml")
trn_text = open(trn, encoding="utf-8").read()
trn_blocks, trn_list = scan_blocks(trn)
for fields in trn_list:
    image = fields.get("image", "")
    platforms = fields.get("platforms", "").replace(" ", "")
    if "linux/amd64" in platforms:
        bad.append(f"trainers.yaml cuda-jetson 不得包含 linux/amd64：{fields.get('platforms', '')}")
    if platforms not in ("[linux/arm64]", "[linux/arm64/v8]"):
        bad.append(f"trainers.yaml cuda-jetson 必须单平台 arm64：{fields.get('platforms', '')}")
    if "nvidia/cuda" in image:
        bad.append(f"trainers.yaml cuda-jetson 不得使用通用 nvidia/cuda 基础：{image}")
    if "-arm64" not in tag_of(image):
        bad.append(f"trainers.yaml cuda-jetson 单架构 tag 必须带 -arm64：{image}")
if trn_blocks == 0:
    bad.append("trainers.yaml 未发现 cuda-jetson 镜像条目")
if not re.search(r"^\s{4}cuda-jetson:\s*\"?[^\"\n]*arm64", trn_text, re.M):
    bad.append("trainers.yaml runtime_images.versions.cuda-jetson 缺失或未带 arm64")

# 3) hardware-capability schema：platform 枚举含 l4t
hc_path = os.path.join(root, "docs/protocol/runtime/hardware-capability.schema.json")
hc = json.load(open(hc_path, encoding="utf-8"))
plat = hc.get("$defs", {}).get("accelerator", {}).get("properties", {}).get("platform", {}).get("enum", [])
if "l4t" not in plat:
    bad.append("hardware-capability.schema.json accelerator.platform 缺少 l4t")

# 4) profile 文档存在
doc = os.path.join(root, "docs/plan/platform/jetson-cuda-l4t-profile.md")
if not os.path.isfile(doc):
    bad.append("缺少 profile 文档 docs/plan/platform/jetson-cuda-l4t-profile.md")

if bad:
    print("[check-jetson-profile] 不合规：", file=sys.stderr)
    for b in bad:
        print("  - " + b, file=sys.stderr)
    sys.exit(1)
print(f"[check-jetson-profile] OK（engines={eng_blocks} trainers={trn_blocks} cuda-jetson 条目）")
PY
