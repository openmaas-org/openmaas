#!/usr/bin/env bash
# 校验训练 flavor 镜像的依赖版本一致性（单一事实源：本脚本 CANON 表）。
#   - 每个 structured spec 必须包含核心依赖且版本等于规范值；
#   - 出现的可选依赖版本必须等于规范值（未出现则跳过）；
#   - 防止 numpy/pyarrow/transformers 等在各 flavor 间漂移（曾致镜像内 numpy 被顶到 2.x）。
#
# 用法：bash deploy/scripts/check-trainer-deps.sh
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
export MAAS_ROOT="$ROOT"
python3 - <<'PY'
import glob, json, os, sys

root = os.environ["MAAS_ROOT"]
tpl_dir = os.path.join(root, "deploy/images/spec-templates")

# 规范版本（唯一事实源）
CORE = {"transformers": "4.46.3", "peft": "0.14.0", "datasets": "3.2.0",
        "accelerate": "1.0.1", "safetensors": "0.4.5", "numpy": "1.26.4", "pyarrow": "16.1.0"}
OPT = {"trl": "0.12.2", "pillow": "10.4.0", "diffusers": "0.31.0", "soundfile": "0.12.1",
       "librosa": "0.10.2", "sentencepiece": "0.2.0", "jiwer": "3.0.4",
       "sentence-transformers": "3.2.1", "scipy": "1.14.1", "torchvision": "0.19.0",
       "numba": "0.60.0", "llvmlite": "0.43.0", "av": "13.1.0", "einops": "0.8.0",
       "pydantic": "2.9.2", "pydantic-settings": "2.2.1", "python-dotenv": "1.0.1",
       "websockets": "12.0", "minio": "7.2.10", "structlog": "24.1.0", "prometheus-client": "0.20.0"}
ALLOW_MISSING_CORE = {"59-train-cuda-jetson"}   # dockerfile 模式（L4T 特例，另行管理）

status = 0
for f in sorted(glob.glob(os.path.join(tpl_dir, "*train*.json"))):
    name = os.path.basename(f)[:-5]
    spec = json.load(open(f, encoding="utf-8"))["spec"]["spec"]
    if name in ALLOW_MISSING_CORE:
        continue
    if (spec.get("output") or {}).get("repository") != "maas/model-trainer":
        continue     # 仅校验训练运行时 flavor 镜像
    build = spec.get("build", {})
    if "frameworks" not in build:
        continue
    fw = {x["name"]: str(x.get("version")) for x in build["frameworks"]}
    for dep, ver in CORE.items():
        if dep not in fw:
            print(f"[check-trainer-deps] {name}: 缺核心依赖 {dep}=={ver}", file=sys.stderr)
            status = 1
        elif fw[dep] != ver:
            print(f"[check-trainer-deps] {name}: {dep}={fw[dep]} != 规范 {ver}", file=sys.stderr)
            status = 1
    for dep, ver in OPT.items():
        if dep in fw and fw[dep] != ver:
            print(f"[check-trainer-deps] {name}: {dep}={fw[dep]} != 规范 {ver}", file=sys.stderr)
            status = 1

if status == 0:
    print("[check-trainer-deps] OK（核心依赖版本一致）")
sys.exit(status)
PY
