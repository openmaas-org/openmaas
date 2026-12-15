#!/usr/bin/env bash
# fix-docker-insecure-registry.sh 测试：合法/非法/合并/保留键
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../../.." && pwd)"
FIX="$ROOT/deploy/scripts/fix-docker-insecure-registry.sh"
TMP="$(mktemp -d)"; trap 'rm -rf "$TMP"' EXIT
fail=0
check() { if [[ "$2" == "$3" ]]; then echo "PASS $1"; else echo "FAIL $1: '$2' != '$3'"; fail=1; fi; }

# 1) 合法文件合并并保留键
cat > "$TMP/a.json" <<'JSON'
{ "log-level": "warn", "insecure-registries": ["old:5000"] }
JSON
bash "$FIX" --file "$TMP/a.json" --registry registry.example.com:15000 --no-restart >/dev/null
check "保留 log-level" "$(python3 -c "import json;print(json.load(open('$TMP/a.json'))['log-level'])")" "warn"
check "合并 registry" "$(python3 -c "import json;print(','.join(json.load(open('$TMP/a.json'))['insecure-registries']))")" "old:5000,registry.example.com:15000"

# 2) 非法文件被修复并备份
printf '{insecure-registries:[bad]}' > "$TMP/b.json"
bash "$FIX" --file "$TMP/b.json" --registry 1.2.3.4:5000 --no-restart >/dev/null
python3 -m json.tool "$TMP/b.json" >/dev/null && echo "PASS 非法文件已修复" || { echo "FAIL 非法文件未修复"; fail=1; }
ls "$TMP"/b.json.invalid.* >/dev/null 2>&1 && echo "PASS 非法备份存在" || { echo "FAIL 缺少 .invalid 备份"; fail=1; }

# 3) dry-run 不改文件
cp "$TMP/a.json" "$TMP/c.json"; before="$(cat "$TMP/c.json")"
bash "$FIX" --file "$TMP/c.json" --registry extra:1 --dry-run >/dev/null
check "dry-run 不修改" "$(cat "$TMP/c.json")" "$before"

[[ "$fail" == "0" ]] && echo "[test-fix-docker] OK" || { echo "[test-fix-docker] FAILED"; exit 1; }
