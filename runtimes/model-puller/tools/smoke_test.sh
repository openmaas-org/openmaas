#!/usr/bin/env bash
# 基模拉取一键冒烟：登记 → 触发拉取 → 轮询 → 校验状态。
# 依赖：curl、python3；环境变量 BASE（默认 http://localhost:8081/api/v1）。
set -euo pipefail

BASE="${BASE:-http://localhost:8081/api/v1}"
TENANT="${TENANT:-0}"
MODEL_NAME="${MODEL_NAME:-smoke-Qwen2.5-7B}"
REPO="${REPO:-hf-internal-testing/tiny-random-LlamaForCausalLM}"

jget() { python3 -c "import sys,json;d=json.load(sys.stdin);print(eval(sys.argv[1]))" "$1"; }

echo "[1/5] 登记基模 $MODEL_NAME"
ID=$(curl -s -X POST "$BASE/base-models" \
  -H "Content-Type: application/json" -H "X-Tenant-Id: $TENANT" \
  -d "{\"name\":\"$MODEL_NAME\",\"weightFormat\":\"safetensors\",\"source\":\"hf\",\"sourceRepoId\":\"$REPO\",\"sourceRevision\":\"main\",\"tags\":[\"smoke\"]}" \
  | jget "d['data']['id']")
echo "     baseModelId=$ID"

echo "[2/5] 触发拉取"
TASK=$(curl -s -X POST "$BASE/base-models/$ID/pull" \
  -H "Content-Type: application/json" -H "X-Tenant-Id: $TENANT" -d '{"source":"hf"}' \
  | jget "d['data']['taskId']")
echo "     taskId=$TASK"

echo "[3/5] 轮询任务（最多 60 次 × 3s）"
for _ in $(seq 1 60); do
  STATUS=$(curl -s "$BASE/model-pull-tasks/$TASK" -H "X-Tenant-Id: $TENANT" | jget "d['data']['status']")
  PROGRESS=$(curl -s "$BASE/model-pull-tasks/$TASK" -H "X-Tenant-Id: $TENANT" | jget "d['data']['progress']")
  echo "     status=$STATUS progress=$PROGRESS"
  case "$STATUS" in succeeded|failed|cancelled) break ;; esac
  sleep 3
done

echo "[4/5] 基模状态"
curl -s "$BASE/base-models/$ID" -H "X-Tenant-Id: $TENANT" | jget "d['data']['status']"

echo "[5/5] 完成。task=$TASK status=$STATUS"
