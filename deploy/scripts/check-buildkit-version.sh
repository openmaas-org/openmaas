#!/usr/bin/env bash
# 版本一致性守卫：components.yaml 中 buildkit 与 image-builder 的 defaultTag 必须一致（成对、锁步升级）。
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
python3 - "$ROOT/deploy/images/components.yaml" <<'PY'
import sys
p = sys.argv[1]
tags = {}
role = None
for line in open(p):
    s = line.strip()
    if s.startswith("- role:"):
        role = s.split(":", 1)[1].strip()
    if s.startswith("defaultTag:") and role in ("image-builder", "buildkit"):
        tags[role] = s.split(":", 1)[1].strip().strip('"')
missing = [r for r in ("image-builder", "buildkit") if r not in tags]
if missing:
    print("[check-buildkit-version] 缺少角色标签:", missing, file=sys.stderr); sys.exit(1)
if tags["image-builder"] != tags["buildkit"]:
    print(f"[check-buildkit-version] 版本不一致：image-builder={tags['image-builder']} buildkit={tags['buildkit']}（须锁步）", file=sys.stderr)
    sys.exit(1)
print(f"[check-buildkit-version] OK（{tags['image-builder']}）")
PY
