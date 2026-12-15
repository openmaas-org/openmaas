#!/usr/bin/env bash
# 校验训练控制契约与配方能力声明（Phase 0）：
#   1) trainers.yaml 每个配方必须有完整 control 能力块；
#   2) level 与布尔能力必须一致（L3 全开 / none 全关 / L1 仅 cancel）；
#   3) 训练类配方为 none 时必须登记在 control-gaps.txt（过渡白名单）；
#   4) 白名单不得包含不存在或已接入控制的配方；
#   5) recipes.BINDINGS 中登记的配方 ID 必须存在于 trainers.yaml；
#   6) 声明了 pause/save/periodic 的策略源码必须出现控制内核标记。
#
# 用法：bash deploy/scripts/check-trainer-control.sh
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
export ROOT
python3 - <<'PY'
import os
import re
from pathlib import Path

import yaml

root = Path(os.environ["ROOT"])
manifest_path = root / "deploy/trainers/trainers.yaml"
gaps_path = root / "deploy/trainers/control-gaps.txt"
recipes_path = root / "runtimes/model-trainer/src/model_trainer/config/recipes.py"
src_root = root / "runtimes/model-trainer/src"

errors: list[str] = []

def fail(msg: str) -> None:
    errors.append(msg)

if not manifest_path.exists():
    fail(f"缺少配方清单: {manifest_path}")
    manifest = {"trainers": []}
else:
    manifest = yaml.safe_load(manifest_path.read_text(encoding="utf-8")) or {}

gaps = set()
if gaps_path.exists():
    for line in gaps_path.read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if line and not line.startswith("#"):
            gaps.add(line)
else:
    fail(f"缺少迁移白名单: {gaps_path}")

fields = ["level", "cancel", "pause", "saveCheckpoint", "periodicCheckpoint", "resume", "dynamicLr"]
bool_fields = fields[1:]
non_training_methods = {"eval", "awq", "gptq", "gguf"}

trainers = manifest.get("trainers") or []
by_id = {}
for t in trainers:
    rid = t.get("id")
    if not rid:
        fail("存在缺少 id 的配方")
        continue
    by_id[rid] = t
    ctrl = t.get("control")
    if not isinstance(ctrl, dict):
        fail(f"{rid}: 缺少 control 能力块")
        continue
    for f in fields:
        if f not in ctrl:
            fail(f"{rid}: control 缺少字段 {f}")
    level = ctrl.get("level")
    if level not in {"none", "L1", "L2", "L3", "custom"}:
        fail(f"{rid}: control.level 非法: {level!r}")
    for f in bool_fields:
        if not isinstance(ctrl.get(f), bool):
            fail(f"{rid}: control.{f} 必须为布尔值")
    if level == "L3" and not all(ctrl.get(f) is True for f in bool_fields):
        fail(f"{rid}: level=L3 时六项控制能力必须全部为 true")
    if level == "none" and any(ctrl.get(f) is True for f in bool_fields):
        fail(f"{rid}: level=none 时不得声明控制能力为 true")
    if level == "L1":
        if ctrl.get("cancel") is not True:
            fail(f"{rid}: level=L1 必须 cancel=true")
        if any(ctrl.get(f) is True for f in bool_fields[1:]):
            fail(f"{rid}: level=L1 除 cancel 外不得开启其它能力")
    methods = {str(m).lower() for m in (t.get("methods") or [])}
    is_training = bool(methods - non_training_methods)
    if is_training and level == "none" and rid not in gaps:
        fail(f"{rid}: 训练类配方未接入控制且不在 control-gaps.txt；新增配方必须直接接入")

for rid in sorted(gaps):
    if rid not in by_id:
        fail(f"control-gaps.txt 条目不存在于 trainers.yaml: {rid}")
        continue
    ctrl = by_id[rid].get("control") or {}
    if ctrl.get("level") != "none" and not any(ctrl.get(f) is True for f in bool_fields):
        fail(f"control-gaps.txt 条目已接入控制，请移除: {rid}")

# recipes.py 绑定与策略控制标记
bindings: dict[str, str] = {}
if recipes_path.exists():
    text = recipes_path.read_text(encoding="utf-8")
    for rid, strategy in re.findall(r'"([a-z0-9-]+)"\s*:\s*RecipeBinding\([^)]*strategy="([a-z0-9-]+)"', text):
        bindings[rid] = strategy
    for rid in bindings:
        if rid not in by_id:
            fail(f"recipes.BINDINGS 中的配方不存在于 trainers.yaml: {rid}")
else:
    fail(f"缺少配方绑定文件: {recipes_path}")

# 已知非策略入口（薄封装/评测）不检查策略源码标记
wrapper_ids = {"llama-factory", "unsloth-nvidia", "compress-llm", "eval-hf"}
for rid, t in by_id.items():
    ctrl = t.get("control") or {}
    needs_control = any(ctrl.get(f) is True for f in ("pause", "saveCheckpoint", "periodicCheckpoint"))
    if not needs_control or rid in wrapper_ids:
        continue
    strategy = bindings.get(rid, "hf-peft")
    strategy_file = src_root / "model_trainer" / "training" / "strategies" / f"{strategy.replace('-', '_')}.py"
    if not strategy_file.exists():
        fail(f"{rid}: 找不到策略源码 {strategy_file}")
        continue
    code = strategy_file.read_text(encoding="utf-8")
    markers = ("TrainControl", "apply_hf_directives", "_build_callback", "build_hf_control_callback")
    if not any(marker in code for marker in markers):
        fail(f"{rid}: 声明了控制能力，但策略 {strategy} 未见控制内核标记")

if errors:
    print("[check-trainer-control] FAIL", file=os.sys.stderr)
    for e in errors:
        print(f"  - {e}", file=os.sys.stderr)
    raise SystemExit(1)
print(f"[check-trainer-control] OK（{len(by_id)} recipes, {len(gaps)} gaps）")
PY
