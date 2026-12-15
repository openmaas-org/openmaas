#!/usr/bin/env bash
# 校验训练运行时插件注册表（M1-1）：
#   1) registry.py 声明的内置模块必须存在，且实现模块内出现 register( 调用；
#   2) 禁止目录扫描式动态发现（walk/glob/iter_modules/pkgutil）。
# 目的：扩展走"新增文件 + 注册一行"，禁用不受控的动态发现。
#
# 用法：bash deploy/scripts/check-trainer-plugins.sh
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
SRC="$ROOT/runtimes/model-trainer/src"
REGISTRY="$SRC/model_trainer/config/registry.py"

[[ -f "$REGISTRY" ]] || { echo "[check-trainer-plugins] 缺少文件: $REGISTRY" >&2; exit 2; }

status=0

# 1) 内置模块清单 → 文件存在 + 含 register(
modules="$(sed -n 's/^[[:space:]]*"\(model_trainer[."a-z_]*\)",[[:space:]]*$/\1/p' "$REGISTRY")"
if [[ -z "$modules" ]]; then
  echo "[check-trainer-plugins] registry.py 未声明内置模块（_BUILTIN_MODULES）" >&2
  status=1
fi
while IFS= read -r mod; do
  [[ -z "$mod" ]] && continue
  f="$SRC/${mod//.//}.py"
  if [[ ! -f "$f" ]]; then
    echo "[check-trainer-plugins] 内置模块文件不存在: $mod -> $f" >&2
    status=1
    continue
  fi
  if ! grep -q "register(" "$f"; then
    echo "[check-trainer-plugins] 模块未调用 register(): $mod" >&2
    status=1
  fi
done <<< "$modules"

# 2) 禁止目录扫描
if grep -nE '\b(os\.walk|pathlib\.Path\([^)]*\)\.glob|pkgutil|iter_modules|importlib\.util\.spec_from_file)' "$REGISTRY" >/dev/null; then
  echo "[check-trainer-plugins] registry.py 出现目录扫描/动态发现（应改为显式模块清单）" >&2
  status=1
fi

if [[ "$status" -eq 0 ]]; then
  echo "[check-trainer-plugins] OK（$(printf '%s\n' "$modules" | grep -c . || true) builtin modules）"
fi
exit "$status"
