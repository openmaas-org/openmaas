#!/usr/bin/env bash
# Python 组件包版本自增（pyproject.toml 为唯一事实源；不自动构建/发布镜像）。
# 用法：bash deploy/scripts/bump-python-version.sh <component> [--print]
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
COMP="${1:-}"; MODE="${2:-}"
[[ -n "$COMP" ]] || { echo "usage: $0 <component> [--print]" >&2; exit 2; }
DIR="$ROOT/runtimes/$COMP"
[[ -f "$DIR/pyproject.toml" ]] || { echo "[bump-python] 未找到 $DIR/pyproject.toml" >&2; exit 2; }
python3 - "$DIR" "$MODE" <<'PY'
import re, sys
from pathlib import Path
try:
    import tomllib
except ModuleNotFoundError:
    raise SystemExit('需要 Python 3.11+ tomllib')
root=Path(sys.argv[1]); mode=sys.argv[2] if len(sys.argv)>2 else ''
p=root/'pyproject.toml'; s=p.read_text()
version=tomllib.loads(s).get('project',{}).get('version')
if not version:
    raise SystemExit('pyproject.toml 缺少 project.version')
parts=version.split('.')
while len(parts)<3: parts.append('0')
try:
    patch=int(parts[2])+1
except ValueError:
    raise SystemExit(f'非法版本: {version}')
if patch>9999:
    raise SystemExit('patch 超过 9999，请提升 minor')
new='.'.join(parts[:2]+[str(patch)])
if mode == '--print':
    print(new); raise SystemExit(0)
s2=re.sub(r'(?m)^version\s*=\s*"[^"]*"', f'version = "{new}"', s, count=1)
p.write_text(s2)
init=root/'src'
for f in init.rglob('__init__.py'):
    t=f.read_text()
    if '__version__' in t:
        t=re.sub(r'__version__\s*=\s*"[^"]*"', f'__version__ = "{new}"', t, count=1)
        f.write_text(t)
# node-agent 的 settings 默认值也同步
settings=root/'src/node_agent/settings.py'
if settings.exists():
    t=settings.read_text()
    t=re.sub(r'agent_version: str = "[^"]*"', f'agent_version: str = "{new}"', t, count=1)
    settings.write_text(t)
print(new)
PY
NEW="$(bash "$ROOT/deploy/scripts/bump-python-version.sh" "$COMP" --print)"
if [[ "$MODE" != "--print" ]]; then
  echo "[bump-python] $COMP -> $NEW（pyproject/__version__ 已更新；镜像需另行构建）" >&2
fi
