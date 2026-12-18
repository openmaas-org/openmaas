[English](./pipeline-preflight.en.md) | [简体中文](./pipeline-preflight.md)

# AI Pipeline Unified Preflight

> Date: 2026-11-07
> Goal: Discover blockers before pull, import, training, and deployment to avoid "failing after submission".
> Related: `docs/ref/pipeline-minimal-runbook.md`, `docs/ref/user-manual.md`.

## 1. API and Entry

Preflight API:

```http
POST /api/v1/pipeline/preflight
```

Request:

```json
{
  "baseModelId": "...",
  "datasetId": "...",
  "artifactId": "...",
  "nodeId": "...",
  "engine": "vllm"
}
```

Response:

```json
{
  "status": "PASS|WARN|BLOCK",
  "checks": [
    {"key": "base-model", "label": "基座模型", "status": "PASS", "message": "..."}
  ]
}
```

Page:

```text
/pipeline
```

## 2. Preflight Results

Each check outputs:

```text
PASS  通过
WARN  可继续，不阻断
BLOCK 必须修复
```

Hard blocks and soft warnings are distinguished:

| Type | UI | Behavior | Example |
|---|---|---|---|
| Hard block | Red light | Submission forbidden, must fix | Resource does not exist, dataset unavailable, path out of bounds |
| Soft warning | Yellow light | Startup allowed, only risk prompt | Insufficient disk space, runtime temporarily offline, license pending confirmation |

Default pipeline rules:

- If BLOCK exists: forbid entering the next stage.
- If WARN exists: allow continuing, only prompt, no additional confirmation required.
- All PASS: automatically enter the next stage.

## 3. Stage 0: Environment and Sources

| Check | Pass Criteria | Failure Handling |
|---|---|---|
| User login | JWT valid, tenant correct | Log in again |
| License | Model/dataset allows fine-tuning and target use | Unknown license goes to manual approval |
| Source reachable | HF/ModelScope accessible | Check network/mirror endpoint |
| Token | Private repository Token valid | Configure Secret/Token |
| Disk | Target node disk > estimated size × 1.2 | Clean up or switch node |
| Object storage | MinIO writable | Check credentials/capacity |

### License Preflight

Must confirm:

```text
[ ] 允许商用
[ ] 允许微调
[ ] 允许再分发（如需要）
[ ] 允许模型产物发布（如需要）
```

Unknown license:

```text
WARN → 提示风险，不阻断
```

The platform already has a scanned license whitelist/blacklist that can serve as the preflight basis; however, preflight should use the source license before pull/import.

## 4. Stage 1: Base Model

| Check | Pass Criteria |
|---|---|
| Source repository | `org/model` format is valid |
| Source Meta | `known=true` or manual fill-in allowed |
| License | Acceptable |
| Puller | ≥1 online |
| Disk | Sufficient |
| Pull result | succeeded |
| Model status | available |
| Variant | ≥1 schedulable |
| Scan | succeeded or manually released |

Blocking conditions:

- No online puller
- Repository does not exist
- License prohibited
- Insufficient disk
- No available variant

## 5. Stage 2: Dataset

| Check | Pass Criteria |
|---|---|
| Source repository | Valid format |
| Importer | ≥1 online |
| Import job | succeeded |
| Active import | Wait/reuse when an active job exists, do not trigger repeatedly |
| Dataset status | available |
| manifest | Exists and readable |
| Scan | succeeded / acceptable |
| Format | Supported by trainer |
| Training split | `train` exists or can be generated |
| Field mapping | Alpaca must have instruction/output; empty output blocks |
| Token length | Output truncation ratio acceptable |
| Inter-sample separator | Explicit EOS/template |
| Training effectiveness | loss non-zero, grad_norm normal |
| License | Acceptable |
| PII | De-identified or allowed for use |

Blocking conditions:

- Data format unsupported
- manifest missing
- Training split does not exist and cannot be generated
- Dataset frozen/archived
- License prohibited

## 6. Stage 3: Training

| Check | Pass Criteria |
|---|---|
| Base variant | schedulable |
| Dataset | available + train split |
| Recipe | Supports current model/modality |
| Training image | Available |
| Runtime | model-trainer online |
| GPU/CPU | Meets recipe requirements |
| GPU memory | Estimated < available GPU memory |
| Disk | Sufficient for checkpoint |
| Tenant quota | Not exceeded |
| Concurrency | Does not exceed training concurrency limit |

Blocking conditions:

- Insufficient resources
- Image missing
- Data format incompatible
- License/compliance block
- Conflicting training job already exists

## 7. Stage 4: Artifact and Evaluation

| Check | Pass Criteria |
|---|---|
| Artifact | Files complete |
| Loadability | adapter/weights recognizable |
| artifact metadata | baseModelId/format complete, no temporary paths |
| Engine compatibility | vLLM/Ollama/llama-cpp supports this artifact type |
| Model Card | Required fields complete |
| License | Declared |
| Evaluation | Reaches gate threshold |
| Promotion | Target stage allowed |

Blocking conditions:

- Artifact not loadable
- Required Model Card fields missing
- Evaluation gate failed
- License incompatible

## 8. Stage 5: Inference Deployment

| Check | Pass Criteria |
|---|---|
| Inference runtime | ≥1 online |
| adapter base | artifact.baseModelId matches the endpoint |
| CPU adapter | CPU scenario has a formal adapter inference engine |
| Engine | Supports model format |
| GPU memory | Estimated < available GPU memory |
| Port | Available |
| API Key | Generated or explicitly disabled |
| Context | Set |
| Cold start | Wake-up policy configured |
| Health check | Executable |

Blocking conditions:

- No inference runtime
- Engine unsupported
- Insufficient GPU memory
- Port conflict
- Model/artifact not loadable

### Cold Start Warm-up Recommendations

After deployment, perform:

1. readiness probe
2. One lightweight chat/completions warm-up request
3. Record first-token latency
4. Confirm running before serving external traffic

## 9. Stage 6: Frontend Access

| Check | Pass Criteria |
|---|---|
| Service visibility | Visible to current tenant |
| Authentication | JWT or API Key valid |
| Permission | `inference:read` / invocation permission |
| Chat | Returns non-empty |
| SSE | Streaming works normally |
| Error code | No 401/403/404 |
| Quota | Not exceeded |

Blocking conditions:

- 401/403
- Service not visible
- Endpoint cold and cannot wake up
- Quota exhausted

## 10. Preflight Output Template

```text
预检时间:
执行人:
目标阶段: pull / import / train / deploy / chat

PASS:
WARN:
BLOCK:

结论: 允许 / 有条件允许 / 阻断
确认人:
备注:
```

## 10. Automation Runner Idempotent Preflight

Before each step, Runner must check for duplicates first:

```text
基座模型：source + repoId + revision
数据集：source + repoId
训练任务：任务名/幂等键
推理端点：端点名 + 租户
```

Rules:

- Exists and status satisfies → reuse and record ID
- Exists but abnormal status → repair or stop, do not recreate
- Does not exist → create and poll terminal state
- All stages output a unified Run ID
- On failure, preserve the scene and do not automatically clean up evidence

## 12. Recommended Implementation Order

1. First use as a manual Runbook.
2. Connect checks to the UI preflight panel.
3. Pipeline orchestration automatically executes preflight before stage transitions.
4. Write preflight results to pipeline run records/audit.
5. Add caching to large-table queries and source queries to avoid slow preflight.
