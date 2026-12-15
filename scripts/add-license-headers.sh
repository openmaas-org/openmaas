#!/usr/bin/env bash
# =============================================================
# 批量添加文件头部版权注释
# 用法：bash scripts/add-license-headers.sh
# 特性：幂等（已含版权声明则跳过）；跳过生成目录；Python 保留 shebang 首行。
# =============================================================
set -eu

PROJECT_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

COPYRIGHT_MARK="Copyright (c) 2026 清如许 <solomonxu@163.com>"

LINE1="AI-MaaS - AI Model as a Service Platform"
LINE2="$COPYRIGHT_MARK"
LINE3="SPDX-License-Identifier: Apache-2.0"

# 生成/依赖/缓存目录过滤
SKIP_RE='(node_modules|dist|/target/|__pycache__|\.eggs|egg-info|venv|\.pytest_cache)'

already_has_header() {
  grep -q "Copyright (c) 2026 清如许" "$1" 2>/dev/null
}

skipped_path() {
  echo "$1" | grep -qE "$SKIP_RE"
}

insert_block() {
  # $1=file  $2=open  $3=prefix  $4=close  （open/close 可为空）
  local file="$1" open="$2" prefix="$3" close="$4"
  local tmp
  tmp="$(mktemp)"
  {
    [ -n "$open" ] && printf '%s\n' "$open"
    printf '%s%s\n' "$prefix" "$LINE1"
    printf '%s%s\n' "$prefix" "$LINE2"
    printf '%s%s\n' "$prefix" "$LINE3"
    [ -n "$close" ] && printf '%s\n' "$close"
    printf '\n'
  } > "$tmp"

  if head -n 1 "$file" 2>/dev/null | grep -q '^#!'; then
    # 保留 shebang 在第一行
    local body
    body="$(mktemp)"
    cp "$tmp" "$body"
    {
      head -n 1 "$file"
      cat "$body"
      tail -n +2 "$file"
    } > "$tmp.final"
    mv "$tmp.final" "$file"
    rm -f "$body" "$tmp"
  else
    cat "$file" >> "$tmp"
    mv "$tmp" "$file"
  fi
}

add_c_block() {  # .java / .ts
  local file="$1"
  already_has_header "$file" && return
  skipped_path "$file" && return
  insert_block "$file" "/*" " * " " */"
  echo "已添加: $file"
}

add_html_comment() {  # .vue
  local file="$1"
  already_has_header "$file" && return
  skipped_path "$file" && return
  insert_block "$file" "<!--" "  " "-->"
  echo "已添加: $file"
}

add_hash_comment() {  # .py
  local file="$1"
  already_has_header "$file" && return
  skipped_path "$file" && return
  insert_block "$file" "" "# " ""
  echo "已添加: $file"
}

echo "===== 前端 .ts / .vue ====="
find "$PROJECT_ROOT/maas-web/src" -type f \( -name "*.ts" -o -name "*.vue" \) -print0 2>/dev/null |
  while IFS= read -r -d '' file; do
    case "$file" in
      *.ts) add_c_block "$file" ;;
      *.vue) add_html_comment "$file" ;;
    esac
  done

echo "===== 后端 Java（src/main/java）====="
find "$PROJECT_ROOT" -path "*/src/main/java/*.java" -not -path "*/target/*" -type f -print0 2>/dev/null |
  while IFS= read -r -d '' file; do
    add_c_block "$file"
  done

echo "===== Python（runtimes）====="
find "$PROJECT_ROOT/runtimes" -name "*.py" -type f \
  -not -path "*/__pycache__/*" -not -path "*/.eggs/*" -not -path "*/egg-info/*" -print0 2>/dev/null |
  while IFS= read -r -d '' file; do
    add_hash_comment "$file"
  done

echo "===== 完成 ====="
