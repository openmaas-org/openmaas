#!/usr/bin/env bash
# 校验 imagegen-worker 的 transformers/diffusers/peft 版本在 spec、Dockerfile、pyproject 一致。
set -euo pipefail
cd "$(dirname "$0")/../.."

python3 - <<'PY'
import json
import sys
from pathlib import Path

spec = json.loads(Path('deploy/images/spec-templates/75-imagegen-amd.json').read_text())
build = spec['spec']['spec']['build']
versions = {}
for item in build.get('pip', []):
    if item.get('name') in ('peft', 'diffusers'):
        versions[item['name']] = str(item.get('version', ''))
for item in build.get('frameworks', []):
    if item.get('name') == 'transformers':
        versions['transformers'] = str(item.get('version', ''))
pyproject = Path('runtimes/imagegen-worker/pyproject.toml').read_text()
dockerfile = Path('runtimes/imagegen-worker/Dockerfile').read_text()
fail = []
for name, expected in versions.items():
    if not expected:
        fail.append(f'spec 未固定 {name} 版本')
        continue
    if f'{name}=={expected}' not in pyproject and f'"{name}=={expected}"' not in pyproject:
        fail.append(f'pyproject.toml 未锁定 {name}=={expected}')
    if f"{name}=={expected}" not in dockerfile:
        fail.append(f'Dockerfile 未锁定 {name}=={expected}')
if versions.get('peft') != '0.21.2':
    fail.append('peft 必须固定 0.21.2（兼容 transformers 5.20.2）')
if not versions.get('transformers', '').startswith('5.'):
    fail.append('transformers 必须固定 5.x')
if versions.get('diffusers') != '0.41.0':
    fail.append('diffusers 必须固定 0.41.0')
if fail:
    print('\n'.join(f'[FAIL] {item}' for item in fail))
    sys.exit(1)
print('[check-imagegen-deps] OK', versions)
PY
