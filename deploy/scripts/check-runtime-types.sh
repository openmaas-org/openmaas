#!/usr/bin/env bash
# 校验运行时类型/错误码在各处的“单一事实源”一致性：
#   1) deploy/images/components.yaml 声明的 role  vs  Java WsRuntimeType  vs  Python RuntimeType
#   2) WS errorCode：Java WsErrorCode  vs  Python ErrorCode  vs  docs/protocol/ws-message-schema.json
#      （含 code/名称/retryable 三项一致）
# 目的：防止新增角色/错误码未同步到任一侧，导致心跳解析失败或 TASK_ERROR 解析异常。
#
# 用法：bash deploy/scripts/check-runtime-types.sh
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
COMPONENTS="$ROOT/deploy/images/components.yaml"
JAVA_ENUM="$ROOT/maas-common/common-runtime-ws/src/main/java/com/maas/common/runtime/ws/WsRuntimeType.java"
PY_ENUM="$ROOT/runtimes/common/maas_runtime/protocol.py"
JAVA_ERR="$ROOT/maas-common/common-runtime-ws/src/main/java/com/maas/common/runtime/ws/WsErrorCode.java"
WS_SCHEMA="$ROOT/docs/protocol/ws-message-schema.json"

for f in "$COMPONENTS" "$JAVA_ENUM" "$PY_ENUM" "$JAVA_ERR" "$WS_SCHEMA"; do
  [[ -f "$f" ]] || { echo "[check-runtime-types] 缺少文件: $f" >&2; exit 2; }
done

comp_roles="$(grep -oE '^[[:space:]]*-[[:space:]]*role:[[:space:]]*[A-Za-z0-9._-]+' "$COMPONENTS" \
  | sed -E 's/.*role:[[:space:]]*//' | sort -u)"
java_types="$(grep -oE '^[[:space:]]*[A-Z0-9_]+\(\"[a-z0-9.-]+\"\)' "$JAVA_ENUM" \
  | sed -E 's/.*\("([a-z0-9.-]+)"\).*/\1/' | sort -u)"
py_types="$(grep -oE '^[[:space:]]*[A-Z0-9_]+[[:space:]]*=[[:space:]]*\"[a-z0-9.-]+\"' "$PY_ENUM" \
  | sed -E 's/.*\"([a-z0-9.-]+)\".*/\1/' | sort -u)"

status=0
missing_java="$(comm -23 <(printf '%s\n' "$comp_roles") <(printf '%s\n' "$java_types"))"
if [[ -n "$missing_java" ]]; then
  echo "[check-runtime-types] components.yaml 中以下 role 未在 WsRuntimeType 定义：" >&2
  printf '  - %s\n' $missing_java >&2
  status=1
fi

diff_py="$(comm -3 <(printf '%s\n' "$java_types") <(printf '%s\n' "$py_types"))"
if [[ -n "$diff_py" ]]; then
  echo "[check-runtime-types] WsRuntimeType 与 Python RuntimeType 不一致：" >&2
  printf '  %s\n' $diff_py >&2
  status=1
fi

# ---- WS 错误码一致性（Java WsErrorCode / Python ErrorCode / ws-message-schema.json）----
java_err="$(grep -oE '^[[:space:]]*[A-Z0-9_]+\([0-9]+,[[:space:]]*"[A-Z_]+",[[:space:]]*(true|false)\)' "$JAVA_ERR" \
  | sed -E 's/^[[:space:]]*([A-Z0-9_]+)\(([0-9]+),[[:space:]]*"[A-Z_]+",[[:space:]]*(true|false)\).*/\1=\2/' | sort -u)"
java_err_retry="$(grep -oE '^[[:space:]]*[A-Z0-9_]+\([0-9]+,[[:space:]]*"[A-Z_]+",[[:space:]]*true\)' "$JAVA_ERR" \
  | sed -E 's/^[[:space:]]*([A-Z0-9_]+)\(.*/\1/' | sort -u)"
py_err="$(grep -oE '^[[:space:]]*[A-Z0-9_]+[[:space:]]*=[[:space:]]*[0-9]+' "$PY_ENUM" \
  | sed -E 's/^[[:space:]]*([A-Z0-9_]+)[[:space:]]*=[[:space:]]*([0-9]+).*/\1=\2/' | sort -u)"
py_err_retry="$(awk '/^_RETRYABLE = \{/,/^\}/' "$PY_ENUM" | grep -oE 'ErrorCode\.[A-Z0-9_]+' | sed 's/ErrorCode\.//' | sort -u)"
schema_err="$(awk '/"errorCode"[[:space:]]*:/,/^[[:space:]]*\},/' "$WS_SCHEMA" | grep -oE '\b[0-9]{4}\b' | sort -u)"

if [[ -z "$java_err" || -z "$py_err" || -z "$schema_err" ]]; then
  echo "[check-runtime-types] 无法解析错误码（java/py/schema 有空集）" >&2
  status=1
fi

diff_err_py="$(comm -3 <(printf '%s\n' "$java_err") <(printf '%s\n' "$py_err"))"
if [[ -n "$diff_err_py" ]]; then
  echo "[check-runtime-types] WsErrorCode 与 Python ErrorCode 不一致（名称=码）：" >&2
  printf '  %s\n' $diff_err_py >&2
  status=1
fi

java_err_codes="$(printf '%s\n' "$java_err" | sed -E 's/.*=//' | sort -u)"
diff_err_schema="$(comm -3 <(printf '%s\n' "$java_err_codes") <(printf '%s\n' "$schema_err"))"
if [[ -n "$diff_err_schema" ]]; then
  echo "[check-runtime-types] WsErrorCode 与 ws-message-schema.json errorCode 枚举不一致（码）：" >&2
  printf '  %s\n' $diff_err_schema >&2
  status=1
fi

diff_err_retry="$(comm -3 <(printf '%s\n' "$java_err_retry") <(printf '%s\n' "$py_err_retry"))"
if [[ -n "$diff_err_retry" ]]; then
  echo "[check-runtime-types] WsErrorCode 与 Python ErrorCode 的 retryable 不一致：" >&2
  printf '  %s\n' $diff_err_retry >&2
  status=1
fi

if [[ "$status" -eq 0 ]]; then
  echo "[check-runtime-types] OK（components=$(printf '%s\n' "$comp_roles" | grep -c . || true) roles, $(printf '%s\n' "$java_types" | grep -c . || true) types, $(printf '%s\n' "$java_err" | grep -c . || true) error codes）"
fi
exit "$status"
