#!/usr/bin/env bash
# =============================================================
# check-apps.sh —— App Plane 注册表校验
# 用法：bash deploy/scripts/check-apps.sh
# =============================================================
set -euo pipefail
cd "$(dirname "$0")/../.."

python3 - <<'PY'
import re
import sys
from pathlib import Path

import yaml

path = Path("deploy/apps/apps.yaml")
if not path.exists():
    print("[FAIL] 缺少 deploy/apps/apps.yaml")
    sys.exit(1)

data = yaml.safe_load(path.read_text(encoding="utf-8")) or {}
fail = []
if data.get("schemaVersion") != "0.1.0":
    fail.append("schemaVersion 必须为 0.1.0")
apps = data.get("apps")
if not isinstance(apps, dict) or not apps:
    fail.append("apps 必须为非空映射")
    apps = {}

profiles = set()
helm_keys = set()
flags = set()
for app_id, app in apps.items():
    if not re.fullmatch(r"[a-z][a-z0-9-]{1,31}", app_id):
        fail.append(f"{app_id}: app id 不符合 ^[a-z][a-z0-9-]{{1,31}}$")
    if not isinstance(app, dict):
        fail.append(f"{app_id}: 配置必须是对象")
        continue
    if app.get("enabledByDefault") is not False:
        fail.append(f"{app_id}: enabledByDefault 必须为 false")
    profile = app.get("composeProfile")
    if not profile or profile in profiles:
        fail.append(f"{app_id}: composeProfile 缺失或重复")
    profiles.add(profile)
    helm_key = app.get("helmKey")
    if not helm_key or helm_key in helm_keys:
        fail.append(f"{app_id}: helmKey 缺失或重复")
    helm_keys.add(helm_key)
    flag = app.get("featureFlag")
    if not flag or flag in flags:
        fail.append(f"{app_id}: featureFlag 缺失或重复")
    flags.add(flag)
    services = app.get("services")
    if not isinstance(services, list) or not services:
        fail.append(f"{app_id}: services 必须为非空列表")
    planned = app.get("plannedServices", [])
    if not isinstance(planned, list):
        fail.append(f"{app_id}: plannedServices 必须为列表")
    requires = app.get("requires")
    if not isinstance(requires, list) or not requires:
        fail.append(f"{app_id}: requires 必须为非空列表")
    buckets = app.get("buckets") or {}
    for name in buckets.values():
        if str(name) != "maas-app":
            fail.append(f"{app_id}: 应用桶必须为 maas-app: {name}")
    if app.get("disablePolicy") not in ("keep-data", "purge"):
        fail.append(f"{app_id}: disablePolicy 必须为 keep-data/purge")
    resources = app.get("resources") or {}
    for service in list(services) + list(planned):
        if service not in resources:
            fail.append(f"{app_id}: resources 缺少服务 {service}")

if fail:
    for item in fail:
        print(f"[FAIL] {item}")
    sys.exit(1)
print(f"[check-apps] OK: {len(apps)} app(s): {', '.join(apps)}")
PY
