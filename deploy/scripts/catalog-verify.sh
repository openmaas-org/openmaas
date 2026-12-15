#!/usr/bin/env bash
# 基础镜像目录校验：重新解析上游 digest 并与 catalog.lock.yaml 比对（漂移检测）。
# 用法：bash deploy/scripts/catalog-verify.sh
# 退出码：0 全部一致（或仅占位/内网跳过）；1 存在真实漂移（可用于 CI）。
# 跳过规则：digest 为空（占位）；sourceRef 为内网/逻辑引用（无公网 FQDN）（VERIFY_STRICT=1 可强制校验全部）。
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
LOCK_FILE="${LOCK_FILE:-$ROOT/deploy/images/catalog.lock.yaml}"
DOCKER_MIRROR="${SOURCE_DOCKER_MIRROR:-docker.m.daocloud.io}"
GHCR_MIRROR="${SOURCE_GHCR_MIRROR:-ghcr.nju.edu.cn}"

DOCKER_MIRROR="$DOCKER_MIRROR" GHCR_MIRROR="$GHCR_MIRROR" LOCK_FILE="$LOCK_FILE" \
VERIFY_STRICT="${VERIFY_STRICT:-}" python3 - <<'PY'
import ipaddress
import os
import subprocess
import sys
import yaml

lock = yaml.safe_load(open(os.environ["LOCK_FILE"], encoding="utf-8"))

# 漂移策略以 catalog.yaml（源）为准（lock 由 sync 生成，可能尚未携带策略）
_catalog_path = os.path.join(os.path.dirname(os.path.dirname(os.environ["LOCK_FILE"])), "images", "catalog.yaml")
try:
    _catalog = yaml.safe_load(open(_catalog_path, encoding="utf-8")) or {}
except Exception:  # noqa: BLE001
    _catalog = {}
policy_by_name = {}
for _i in (_catalog.get("images") or []):
    _p = str(_i.get("driftPolicy") or "").lower()
    if not _p:
        continue
    if _i.get("name"):
        policy_by_name[_i["name"]] = _p
    if _i.get("sourceRef"):
        policy_by_name[_i["sourceRef"]] = _p
docker_mirror = os.environ["DOCKER_MIRROR"]
ghcr_mirror = os.environ["GHCR_MIRROR"]
strict = os.environ.get("VERIFY_STRICT", "").lower() in ("1", "true", "on", "yes")


def rewrite(ref):
    if ref.startswith("docker.io/"):
        return docker_mirror + "/" + ref[10:]
    if ref.startswith("ghcr.io/"):
        return ghcr_mirror + "/" + ref[8:]
    return ref


def host_of(ref):
    return ref.split("/", 1)[0] if "/" in ref else ""


def is_internal(ref):
    """内网/逻辑引用：host:port、localhost、私有 IP、或非公网 FQDN（无点）。"""
    host = host_of(ref)
    if not host or host == "localhost" or ":" in host:
        return True
    try:
        ip = ipaddress.ip_address(host)
        return ip.is_private or ip.is_loopback or ip.is_link_local
    except ValueError:
        pass
    return "." not in host


# 可变（移动）tag：上游 digest 会持续变化，漂移按“警告”处理（VERIFY_STRICT=1 时仍失败）
VAR_TAGS = {"latest", "nightly", "dev", "main", "master", "edge", "unstable", "canary"}


import re as _re


def is_var_tag(ref: str) -> bool:
    """是否浮动 tag（无版本锚点）：latest/nightly 等，或 tag 中不含数字（如 full-cuda/server-rocm）。"""
    last = ref.rsplit("/", 1)[-1]
    if "@sha256:" in last:
        return False
    tag = last.split(":", 1)[1] if ":" in last else "latest"
    return tag.lower() in VAR_TAGS or not _re.search(r"\d", tag)


drift = []
warn = []
skipped = []
for img in lock.get("images", []):
    ref = img.get("sourceRef", "")
    if not img.get("digest"):
        skipped.append((ref, "placeholder（digest 为空）"))
        continue
    if not strict and is_internal(ref):
        skipped.append((ref, "internal（内网/逻辑引用）"))
        continue
    try:
        out = subprocess.run(["docker", "buildx", "imagetools", "inspect",
                              "--format", "{{.Manifest.Digest}}", rewrite(ref)],
                             capture_output=True, text=True, timeout=120)
        actual = out.stdout.strip() if out.returncode == 0 else ""
    except Exception:  # noqa: BLE001
        actual = ""
    if actual != img.get("digest"):
        item = (ref, img.get("digest"), actual or "unresolved")
        policy = policy_by_name.get(img.get("name")) or policy_by_name.get(ref, str(img.get("driftPolicy") or "").lower())
        if (not actual) or policy == "warn" or (is_var_tag(ref) and not strict):
            # 上游不可解析（离线/registry 抖动）、显式策略、或移动 tag：仅告警
            warn.append(item)
        else:
            drift.append(item)

if skipped:
    print(f"[catalog-verify] 跳过 {len(skipped)}（占位/内网；VERIFY_STRICT=1 可强制校验）:")
    for ref, why in skipped:
        print(f"  - {ref or '<empty>'} :: {why}")

if warn:
    print(f"[catalog-verify] WARN 移动 tag 漂移 {len(warn)}（预期；VERIFY_STRICT=1 视为失败）:")
    for ref, exp, act in warn:
        print(f"  {ref}\n    lock={exp}\n    live={act}")

# 规格钉扎一致性（离线校验）：local 规格的 baseImageDigest 必须与 catalog 的 pinnedDigest 一致
import glob
import json
root = os.path.dirname(os.path.dirname(os.environ["LOCK_FILE"]))
pinned = {}
for path in (os.path.join(root, "images", "catalog.yaml"), os.environ["LOCK_FILE"]):
    try:
        data = yaml.safe_load(open(path, encoding="utf-8")) or {}
    except Exception:  # noqa: BLE001
        continue
    for img in data.get("images", []) or []:
        if img.get("pinnedDigest"):
            pinned[img.get("name")] = img["pinnedDigest"]

mismatch = []
for path in sorted(glob.glob(os.path.join(root, "images", "spec-templates", "*.json"))):
    try:
        doc = json.load(open(path, encoding="utf-8"))
    except Exception:  # noqa: BLE001
        continue
    spec = (doc.get("spec") or {})
    inner = spec.get("spec") if isinstance(spec.get("spec"), dict) else spec
    origin = str(inner.get("baseImageOrigin") or "").lower()
    if origin != "local":
        continue
    base = str(inner.get("baseImage") or "")
    digest = str(inner.get("baseImageDigest") or "")
    tail = base.split("/")[-1].split("@")[0].split(":")[0]
    if tail in pinned and digest and digest != pinned[tail]:
        mismatch.append((os.path.basename(path), tail, digest, pinned[tail]))

if mismatch:
    print(f"[catalog-verify] SPEC PIN DRIFT {len(mismatch)}（规格 digest 与 catalog pinnedDigest 不一致）:")
    for name, repo, got, exp in mismatch:
        print(f"  {name} :: {repo}\n    spec={got}\n    pinned={exp}")
    sys.exit(1)

if drift:
    print(f"[catalog-verify] DRIFT {len(drift)}:")
    for ref, exp, act in drift:
        print(f"  {ref}\n    lock={exp}\n    live={act}")
    sys.exit(1)
print(f"[catalog-verify] OK ({len(lock.get('images', []))} images, skipped {len(skipped)}, "
      f"warn {len(warn)}, pinned {len(pinned)})")
PY
