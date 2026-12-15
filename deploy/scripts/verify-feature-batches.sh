#!/usr/bin/env bash
# =============================================================
# verify-feature-batches.sh —— P0 功能分批验证
# 用法：
#   bash deploy/scripts/verify-feature-batches.sh inference
#   bash deploy/scripts/verify-feature-batches.sh eval
#   bash deploy/scripts/verify-feature-batches.sh file
#   bash deploy/scripts/verify-feature-batches.sh restart-prepare
#   bash deploy/scripts/verify-feature-batches.sh restart-verify
#   bash deploy/scripts/verify-feature-batches.sh status
#   bash deploy/scripts/verify-feature-batches.sh down
# 可选：
#   --no-build
#   --base-model-id ID
#   --artifact-id ID
#   --eval-set-id ID
#   --inference-id ID
#   --dataset-id ID
# =============================================================
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
COMPOSE_DIR="$ROOT/deploy/docker-compose"
ENV_FILE="$COMPOSE_DIR/.env.quickstart"
BASELINE="$HOME/.openmaas-restart-baseline.json"
MODE="${1:-}"
[[ -n "$MODE" ]] && shift || true
NO_BUILD=false
BASE_MODEL_ID=""
ARTIFACT_ID=""
EVAL_SET_ID=""
INFERENCE_ID=""
DATASET_ID=""
while [[ $# -gt 0 ]]; do
  case "$1" in
    --no-build) NO_BUILD=true; shift;;
    --base-model-id) BASE_MODEL_ID="${2:-}"; shift 2;;
    --artifact-id) ARTIFACT_ID="${2:-}"; shift 2;;
    --eval-set-id) EVAL_SET_ID="${2:-}"; shift 2;;
    --inference-id) INFERENCE_ID="${2:-}"; shift 2;;
    --dataset-id) DATASET_ID="${2:-}"; shift 2;;
    *) echo "[error] unknown arg: $1"; exit 1;;
  esac
done
case "$MODE" in
  inference|eval|file|restart-prepare|restart-verify|status|down) ;;
  *) echo "[error] 用法：$0 inference|eval|file|restart-prepare|restart-verify|status|down"; exit 1;;
esac
command -v docker >/dev/null 2>&1 || { echo "[error] 需要 Docker"; exit 1; }
docker compose version >/dev/null 2>&1 || { echo "[error] 需要 Docker Compose v2"; exit 1; }
command -v curl >/dev/null 2>&1 || { echo "[error] 需要 curl"; exit 1; }
command -v python3 >/dev/null 2>&1 || { echo "[error] 需要 python3"; exit 1; }
if [[ ! -f "$ENV_FILE" ]]; then bash "$ROOT/deploy/scripts/quickstart.sh" --dry-run; else bash "$ROOT/deploy/scripts/quickstart.sh" --dry-run >/dev/null; fi
cd "$COMPOSE_DIR"
dc() { docker compose --env-file "$ENV_FILE" -f docker-compose.yml -f docker-compose.quickstart.yml "$@"; }
INFRA=(postgres redis minio nacos)
COMMON=(admin-service maas-gateway maas-web)
BATCH_SERVICES=(model-service model-puller model-scanner security-clamd dataset-service dataset-importer dataset-scanner dataset-indexer dataset-transformer artifact-service training-service compress-service image-service image-scanner zot serving-service ollama model-ollama-worker eval-service file-service)

if [[ "$MODE" == "status" ]]; then dc ps; docker stats --no-stream; exit 0; fi
if [[ "$MODE" == "down" ]]; then dc stop "${BATCH_SERVICES[@]}" || true; echo "[feature] 已停止批服务"; exit 0; fi

MINIO_IMAGE="$(grep -E '^MINIO_IMAGE=' "$ENV_FILE" | head -1 | cut -d= -f2- || true)"
MINIO_IMAGE="${MINIO_IMAGE:-minio/minio:RELEASE.2025-09-07T16-13-09Z}"
if ! docker image inspect "$MINIO_IMAGE" >/dev/null 2>&1; then docker pull "$MINIO_IMAGE"; fi

BUILD=()
START=()
case "$MODE" in
  inference) BUILD=(admin-service maas-gateway model-service serving-service model-ollama-worker); START=(model-service serving-service ollama model-ollama-worker);;
  eval) BUILD=(admin-service maas-gateway dataset-service artifact-service eval-service serving-service model-service model-ollama-worker); START=(dataset-service artifact-service eval-service serving-service model-service ollama model-ollama-worker);;
  file) BUILD=(admin-service maas-gateway dataset-service artifact-service file-service); START=(dataset-service artifact-service file-service);;
  restart-prepare|restart-verify) BUILD=(); START=(dataset-service artifact-service eval-service model-service);;
esac
if ! $NO_BUILD && [[ ${#BUILD[@]} -gt 0 ]]; then dc build "${BUILD[@]}"; fi
if [[ "$MODE" != "restart-verify" ]]; then
  dc stop "${BATCH_SERVICES[@]}" >/dev/null 2>&1 || true
  dc up -d "${INFRA[@]}"
  dc up -d --no-deps admin-service
  dc up -d --no-deps maas-gateway
  dc up -d --no-deps maas-web
  if [[ ${#START[@]} -gt 0 ]]; then dc up -d --no-deps "${START[@]}"; fi
fi
echo "[feature] 等待网关"
for _ in $(seq 1 90); do curl -fsS http://localhost:18080/actuator/health >/dev/null 2>&1 && break; sleep 2; done

echo "[feature] 等待 admin-service"
for _ in $(seq 1 60); do curl -fsS http://localhost:18090/actuator/health >/dev/null 2>&1 && break; sleep 2; done

# 首次改密后 ADMIN_INITIAL_PASSWORD 已失效，允许用 MAAS_PASS 覆盖。
ADMIN_PASSWORD="${MAAS_PASS:-$(grep -E '^ADMIN_INITIAL_PASSWORD=' "$ENV_FILE" | head -1 | cut -d= -f2-)}"
TOKEN="$(curl -sS -X POST http://localhost:18080/api/v1/auth/token -H 'Content-Type: application/json' --data "{\"username\":\"admin\",\"password\":\"${ADMIN_PASSWORD}\"}" | python3 -c 'import sys,json; print(json.load(sys.stdin).get("token",""))')"
if [[ -z "$TOKEN" ]]; then
  echo "[error] 登录失败：请确认 MAAS_PASS 或 ADMIN_INITIAL_PASSWORD 是当前密码"
  dc logs --tail=80 admin-service || true
  exit 1
fi
api() { curl -sS -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' "$@"; }
json() { python3 -c "import sys,json; d=json.load(sys.stdin); print($1)"; }
wait_api() {
  local path="$1" label="${2:-$1}"
  echo "[feature] 等待 $label"
  for _ in $(seq 1 90); do
    if api "http://localhost:18080$path" 2>/dev/null | python3 -c 'import json,sys; sys.exit(0 if json.load(sys.stdin).get("code")==0 else 1)' 2>/dev/null; then
      return 0
    fi
    sleep 2
  done
  echo "[warn] $label 未在 180 秒内就绪"
  return 0
}

wait_serving() {
  echo "[feature] 等待 serving-service 注册"
  for _ in $(seq 1 60); do
    if curl -fsS -H "Authorization: Bearer $TOKEN"       http://localhost:18080/api/v1/inference-capabilities >/dev/null 2>&1; then
      return 0
    fi
    sleep 2
  done
  echo "[error] serving-service 未注册或网关 503"
  dc logs --tail=120 serving-service || true
  dc logs --tail=80 maas-gateway || true
  return 1
}

case "$MODE" in
  inference)
    wait_serving || exit 1
    wait_api '/api/v1/base-models?page=1&size=1' 'base-models'
    echo "[feature] 可用推理能力"
    api http://localhost:18080/api/v1/inference-capabilities | head -c 1000; echo
    MODELS="$(api 'http://localhost:18080/api/v1/base-models?page=1&size=200')"
    echo "$MODELS" | python3 -c 'import sys,json; d=json.load(sys.stdin).get("data",{}).get("records",[]); [print(m.get("id"),m.get("name"),m.get("weightFormat"),m.get("status")) for m in d if "0.5B" in (m.get("name") or "") or (m.get("weightFormat") or "").lower()=="gguf"]' || true
    if [[ -n "$BASE_MODEL_ID" ]]; then
      NAME="verify-inference-$(date +%Y%m%d-%H%M%S)"
      CREATED="$(api -X POST http://localhost:18080/api/v1/inference-endpoints --data "{\"name\":\"$NAME\",\"baseModelId\":$BASE_MODEL_ID,\"engine\":\"ollama\",\"device\":\"cpu\",\"configJson\":\"{\\\"max_tokens\\\":64}\"}")"
      EID="$(echo "$CREATED" | json 'd.get("data",{}).get("id","")')"
      echo "[feature] endpoint=$EID"
      if [[ -z "$EID" ]]; then
        echo "[error] 创建推理端点失败"
        echo "$CREATED"
        exit 1
      fi
      api -X POST "http://localhost:18080/api/v1/inference-endpoints/$EID/start" >/dev/null || true
      for _ in $(seq 1 60); do ST="$(api "http://localhost:18080/api/v1/inference-endpoints/$EID" | json 'd.get("data",{}).get("status","")')"; [[ "$ST" == "running" ]] && break; [[ "$ST" == "failed" ]] && { echo "[error] endpoint failed"; exit 1; }; sleep 5; done
      echo "[feature] endpoint status=$ST"
      api -X POST http://localhost:18080/api/v1/inference/console/chat --data "{\"endpointId\":$EID,\"prompt\":\"请只回答 OK\",\"maxTokens\":8,\"stream\":false}" | head -c 1000; echo
    else
      echo "[feature] 未提供 --base-model-id；GGUF 基模拉取后重跑"
    fi
    ;;
  eval)
    wait_api '/api/v1/datasets?page=1&size=1' 'datasets'
    wait_api '/api/v1/artifacts?page=1&size=1' 'artifacts'
    wait_api '/api/v1/eval-sets?page=1&size=20' 'eval-sets'
    echo "[feature] eval-sets"
    api 'http://localhost:18080/api/v1/eval-sets?page=1&size=20' | head -c 1000; echo
    echo "[feature] artifacts"
    api 'http://localhost:18080/api/v1/artifacts?page=1&size=20' | head -c 1000; echo
    if [[ -n "$ARTIFACT_ID" && -n "$EVAL_SET_ID" && -n "$INFERENCE_ID" ]]; then
      NAME="verify-eval-$(date +%Y%m%d-%H%M%S)"
      api -X POST http://localhost:18080/api/v1/eval-tasks --data "{\"name\":\"$NAME\",\"artifactId\":$ARTIFACT_ID,\"inferenceInstanceId\":$INFERENCE_ID,\"evalSetId\":$EVAL_SET_ID,\"evalType\":\"auto\",\"method\":\"contains\",\"threshold\":0.5}" | head -c 1000; echo
    else
      echo "[feature] 需要 --artifact-id --eval-set-id --inference-id 才创建评测任务"
    fi
    ;;
  file)
    wait_api '/api/v1/datasets?page=1&size=1' 'datasets'
    echo "[feature] datasets"
    api 'http://localhost:18080/api/v1/datasets?page=1&size=20' | head -c 1000; echo
    if [[ -n "$DATASET_ID" ]]; then
      api "http://localhost:18080/api/v1/files/dataset-preview?domain=dataset&id=$DATASET_ID&rows=5" | head -c 1000; echo
      api "http://localhost:18080/api/v1/files/export-bundle?domain=dataset&id=$DATASET_ID&expiry=600" | head -c 1000; echo
    else
      echo "[feature] 需要 --dataset-id 才执行预览/导出"
    fi
    ;;
  restart-prepare)
    wait_api '/api/v1/base-models?page=1&size=1' 'base-models'
    wait_api '/api/v1/datasets?page=1&size=1' 'datasets'
    wait_api '/api/v1/artifacts?page=1&size=1' 'artifacts'
    wait_api '/api/v1/eval-sets?page=1&size=1' 'eval-sets'
    echo "[feature] 记录重启基线 -> $BASELINE"
    python3 - "$TOKEN" "$BASELINE" <<'PY'
import json,sys,urllib.request
token,out=sys.argv[1],sys.argv[2]
def get(path):
    r=urllib.request.Request('http://localhost:18080'+path,headers={'Authorization':'Bearer '+token})
    return json.load(urllib.request.urlopen(r,timeout=20)).get('data',{})
result={}
for key,path in [('baseModels','/api/v1/base-models?page=1&size=1'),('datasets','/api/v1/datasets?page=1&size=1'),('artifacts','/api/v1/artifacts?page=1&size=1'),('evalSets','/api/v1/eval-sets?page=1&size=1')]:
    try: result[key]=get(path).get('total',0)
    except Exception as e: result[key]=f'error:{e}'
print(json.dumps(result,ensure_ascii=False,indent=2)); json.dump(result,open(out,'w'))
PY
    echo "[feature] 然后执行：wsl --shutdown，启动 Docker Desktop，再运行 restart-verify"
    ;;
  restart-verify)
    echo "[feature] 等待重启后服务"
    for _ in $(seq 1 120); do curl -fsS http://localhost:18080/actuator/health >/dev/null 2>&1 && break; sleep 3; done
    TOKEN="$(curl -sS -X POST http://localhost:18080/api/v1/auth/token -H 'Content-Type: application/json' --data "{\"username\":\"admin\",\"password\":\"${ADMIN_PASSWORD}\"}" | python3 -c 'import sys,json; print(json.load(sys.stdin).get("token",""))')"
    if [[ -z "$TOKEN" ]]; then
      echo "[error] 重启后登录失败：请设置 MAAS_PASS 为当前密码"
      exit 1
    fi
    echo "[feature] 登录通过；基线文件：$BASELINE"
    cat "$BASELINE" 2>/dev/null || true
    ;;
esac
echo "[feature] 完成：$MODE"
