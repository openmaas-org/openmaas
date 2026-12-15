#!/usr/bin/env bash
# 校验模态枚举在各契约中一致（单一事实源：trainer-manifest $defs/modality）。
#   - docs/protocol/runtime/trainer-manifest.schema.json  ($defs.modality.enum)
#   - docs/protocol/runtime/model-asset.schema.json        (properties.modality.enum)
#   - docs/protocol/runtime/dataset-asset.schema.json      (properties.modality.enum)
#   - dataset-asset layout 枚举非空且取自固定集合
#
# 用法：bash deploy/scripts/check-modality.sh
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
export MAAS_ROOT="$ROOT"
python3 - <<'PY'
import json, os, sys

root = os.environ["MAAS_ROOT"]
base = os.path.join(root, "docs/protocol/runtime")

def load(p):
    with open(os.path.join(base, p), encoding="utf-8") as f:
        return json.load(f)

manifest = load("trainer-manifest.schema.json")
model = load("model-asset.schema.json")
dataset = load("dataset-asset.schema.json")

ref = set(manifest["$defs"]["modality"]["enum"])
model_enum = set(x for x in model["properties"]["modality"]["enum"] if x is not None)
dataset_enum = set(x for x in dataset["properties"]["modality"]["enum"] if x is not None)

status = 0
if not ref:
    print("[check-modality] trainer-manifest modality 枚举为空", file=sys.stderr)
    status = 1
for name, s in (("model-asset", model_enum), ("dataset-asset", dataset_enum)):
    if s != ref:
        print(f"[check-modality] {name} modality 枚举与标准不一致：{sorted(s)} != {sorted(ref)}", file=sys.stderr)
        status = 1

layout = set(x for x in dataset["properties"]["layout"]["enum"] if x is not None)
allowed_layout = {"single", "dir", "shard", "manifest"}
if not layout or not layout <= allowed_layout:
    print(f"[check-modality] dataset layout 枚举异常：{sorted(layout)}", file=sys.stderr)
    status = 1

if status == 0:
    print(f"[check-modality] OK（modality={sorted(ref)}; layout={sorted(layout)}）")
sys.exit(status)
PY
