#!/usr/bin/env bash
# =============================================================
# check-naming.sh —— AI-MaaS 服务/运行时命名规范校验
# 规范唯一事实源：docs/naming-convention.md
# 用法：bash deploy/scripts/check-naming.sh
# =============================================================
set -euo pipefail
cd "$(dirname "$0")/../.."

python3 - <<'PY'
import re
import sys
import pathlib

FAIL = []


def parse_compose(path):
    """解析 compose 中每个 service 的 container_name 与 maas.role 标签。"""
    text = pathlib.Path(path).read_text(encoding="utf-8")
    cur = None
    out = {}
    for line in text.splitlines():
        m = re.match(r"^  ([A-Za-z0-9_.-]+):\s*(?:#.*)?$", line)
        if m:
            cur = m.group(1)
            out.setdefault(cur, {})
            continue
        if cur is None:
            continue
        m = re.match(r"^    container_name:\s*(\S+)", line)
        if m:
            out[cur]["container_name"] = m.group(1)
        m = re.match(r'^      maas\.role:\s*"([^"]+)"', line)
        if m:
            out[cur]["role"] = m.group(1)
    return out


# 1) 管理面：service key 以 -service 结尾时，container_name 应为 maas-<key>
mgmt = parse_compose("deploy/docker-compose/compose/management.yml")
for key, val in mgmt.items():
    if key.endswith("-service"):
        cn = val.get("container_name")
        if cn != "maas-" + key:
            FAIL.append(f"[compose/management] {key}: container_name={cn} 期望 maas-{key}")

# 2) 运行时：带 maas.role 标签者，container_name 应为 maas-<role>
runtime = parse_compose("deploy/docker-compose/compose/runtime.yml")
for key, val in runtime.items():
    role = val.get("role")
    cn = val.get("container_name")
    if role:
        if not re.match(r"^[a-z]+-[a-z0-9-]+$", role):
            FAIL.append(f"[compose/runtime] {key}: role={role} 不符 <domain>-<role>")
        if cn != "maas-" + role:
            FAIL.append(f"[compose/runtime] {key}: container_name={cn} 期望 maas-{role}")

# 2.1) App Plane：应用服务 container_name 必须为 maas-<service key>
for path in sorted(pathlib.Path("deploy/docker-compose/compose/apps").glob("*.yml")):
    for key, val in parse_compose(str(path)).items():
        if key.endswith("-service"):
            cn = val.get("container_name")
            if cn != "maas-" + key:
                FAIL.append(f"[compose/apps] {path.name}: {key}: container_name={cn} 期望 maas-{key}")

# 3) components.yaml：repository=maas/<role>；alias 唯一；canonical 不冲突 deprecatedAliases
cy = pathlib.Path("deploy/images/components.yaml").read_text(encoding="utf-8")
roles = re.findall(r"^\s*-\s*role:\s*(\S+)", cy, re.M)
repos = re.findall(r"^\s*repository:\s*(\S+)", cy, re.M)
aliases = re.findall(r"^\s*alias:\s*(\S+)", cy, re.M)
deprecated = re.findall(r"deprecatedAliases:\s*\[([^\]]*)\]", cy)
if len(roles) != len(repos):
    FAIL.append("[components.yaml] role/repository 数量不一致")
for role, repo in zip(roles, repos):
    if repo != "maas/" + role:
        FAIL.append(f"[components.yaml] role={role}: repository={repo} 期望 maas/{role}")
if len(set(aliases)) != len(aliases):
    dup = [a for a in set(aliases) if aliases.count(a) > 1]
    FAIL.append(f"[components.yaml] alias 重复: {dup}")
dep_flat = [d.strip().strip('"') for group in deprecated for d in group.split(",") if d.strip()]
for d in dep_flat:
    if d in roles:
        FAIL.append(f"[components.yaml] 旧名 {d} 与 canonical role 冲突")
    if d in aliases:
        FAIL.append(f"[components.yaml] 旧名 {d} 与某 alias 冲突")

# 4) Python 运行时 runtime_type 直写字面量应为 canonical role
canonical = set(roles)
for path in pathlib.Path("runtimes").glob("*/src/*/main.py"):
    for rt in re.findall(r'runtime_type="([^"]+)"', path.read_text(encoding="utf-8")):
        if rt not in canonical:
            FAIL.append(f"[runtimes] {path}: runtime_type={rt} 非 canonical role")

# 5) WsRuntimeType 含 image-scanner 且保留 scanner 兼容
ws = pathlib.Path("maas-common/common-runtime-ws/src/main/java/com/maas/common/runtime/ws/WsRuntimeType.java").read_text(encoding="utf-8")
if 'IMAGE_SCANNER("image-scanner")' not in ws:
    FAIL.append("[WsRuntimeType] 缺少 IMAGE_SCANNER(\"image-scanner\")")
if '"scanner", IMAGE_SCANNER' not in ws:
    FAIL.append("[WsRuntimeType] 缺少旧名 scanner -> IMAGE_SCANNER 兼容")

# 6) schema wsRuntimeType 枚举与 WsRuntimeType wire 值一致
import json
schema = json.loads(pathlib.Path("docs/protocol/ws-message-schema.json").read_text(encoding="utf-8"))
schema_enum = set(schema["$defs"]["wsRuntimeType"]["enum"])
java_wire = set(re.findall(r'^\s+[A-Z_]+\(\s*"([a-z0-9-]+)"\s*\)', ws, re.M))
if java_wire != schema_enum:
    FAIL.append(f"[schema] wsRuntimeType 枚举与 WsRuntimeType 不一致：仅 Java={sorted(java_wire - schema_enum)} 仅 schema={sorted(schema_enum - java_wire)}")

# 7) GPU 覆盖：服务名必须与 runtime 一致，vLLM 镜像使用 canonical repository
gpu_text = pathlib.Path("deploy/docker-compose/docker-compose.gpu.yml").read_text(encoding="utf-8")
if re.search(r"^  inference-worker:", gpu_text, re.M):
    FAIL.append("[compose/gpu] 不得使用旧服务名 inference-worker；应为 model-inference-worker")
if not re.search(r"^  model-inference-worker:", gpu_text, re.M):
    FAIL.append("[compose/gpu] 缺少 model-inference-worker 覆盖")
if "maas/model-inference-worker:" not in gpu_text or "@sha256:" not in gpu_text:
    FAIL.append("[compose/gpu] vLLM 镜像默认值应为 maas/model-inference-worker:<tag>@sha256:<digest>")
if "INFER_GPU_BASE_IMAGE" not in gpu_text:
    FAIL.append("[compose/gpu] vLLM 底座应使用 INFER_GPU_BASE_IMAGE（避免与 CPU INFER_BASE_IMAGE 混用）")

llama_text = pathlib.Path("deploy/docker-compose/docker-compose.llamacpp.yml").read_text(encoding="utf-8")
if not re.search(r"^  model-inference-worker:", llama_text, re.M):
    FAIL.append("[compose/llamacpp] 缺少 model-inference-worker 覆盖")
if "maas/model-inference-worker:" not in llama_text or "@sha256:" not in llama_text:
    FAIL.append("[compose/llamacpp] llama.cpp 镜像默认值应为 maas/model-inference-worker:<tag>@sha256:<digest>")
if "INFER_LLAMACPP_BASE_IMAGE" not in llama_text:
    FAIL.append("[compose/llamacpp] llama.cpp 底座应使用 INFER_LLAMACPP_BASE_IMAGE")

comp_text = pathlib.Path("deploy/docker-compose/docker-compose.compressor-gguf.yml").read_text(encoding="utf-8")
if not re.search(r"^  model-compressor:", comp_text, re.M):
    FAIL.append("[compose/compressor-gguf] 缺少 model-compressor 覆盖")
if "maas/model-compressor:" not in comp_text or "@sha256:" not in comp_text:
    FAIL.append("[compose/compressor-gguf] GGUF 镜像默认值应为 maas/model-compressor:<tag>@sha256:<digest>")

gptq_text = pathlib.Path("deploy/docker-compose/docker-compose.compressor-gptq.yml").read_text(encoding="utf-8")
if not re.search(r"^  model-compressor:", gptq_text, re.M):
    FAIL.append("[compose/compressor-gptq] 缺少 model-compressor 覆盖")
if "maas/model-compressor:" not in gptq_text or "@sha256:" not in gptq_text:
    FAIL.append("[compose/compressor-gptq] GPTQ 镜像默认值应为 maas/model-compressor:<tag>@sha256:<digest>")

print(f"components roles={len(roles)} management={len(mgmt)} runtime={len(runtime)}")
if FAIL:
    print("\n命名规范校验失败：")
    for f in FAIL:
        print("  - " + f)
    sys.exit(1)
print("命名规范校验通过 ✅")
PY
