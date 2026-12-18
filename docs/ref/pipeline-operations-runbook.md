[简体中文](./pipeline-operations-runbook.md) | [English](./pipeline-operations-runbook.en.md)

# AI 流水线运维 Runbook

> 关联：ADR-0027、`docs/records/platform/2026-11-10-pipeline-p2-resource-cost.md`

## 1. 关键指标

pipeline-service：

```text
GET /actuator/prometheus
```

指标：

```text
maas_pipeline_runs_total{status="SUCCEEDED|FAILED|CANCELLED"}
maas_pipeline_stage_failed_total{stage="..."}
maas_pipeline_lease_reclaimed_total
```

## 2. 运行卡在 QUEUED

检查：

```bash
TOKEN=$(cat /tmp/opencode/maas_token)
curl -s -H "Authorization: Bearer $TOKEN" \
  'http://localhost:18080/api/v1/pipeline/runs?status=QUEUED&page=1&size=20'
```

SQL：

```sql
select run_id,status,available_at,lease_owner,lease_until
from pipeline.pipeline_run
where status='QUEUED';
```

处理：

- 确认 `MAAS_PIPELINE_EXECUTOR_ENABLED=true`
- 重启 pipeline-service
- 检查 DB 租约和 `available_at`

## 3. 租约失联

```sql
select run_id,status,lease_owner,lease_until,lease_attempt,max_lease_attempts
from pipeline.pipeline_run
where status='RUNNING';
```

- `lease_until` 过期后其他副本可接管
- 超过 `max_lease_attempts` 自动 FAILED
- 查看日志：

```bash
docker logs -f maas-pipeline-service | grep 'PIPELINE LEASE'
```

## 4. 审批卡住（可选）

审批默认关闭。仅在 `MAAS_PIPELINE_APPROVAL_ENABLED=true` 时启用。

```sql
select run_id,approval_status,approval_level,approval_required,created_at
from pipeline.pipeline_run
where approval_status='PENDING';
```

- 超时提醒：`MAAS_PIPELINE_APPROVAL_TIMEOUT_HOURS`
- 检查成本中心审批规则：

```text
/pipeline/cost-centers
```

## 5. 预算异常

```text
GET /api/v1/pipeline/budgets/summary?periodMonth=yyyy-MM
```

检查：

- 项目预算
- 父部门预算
- 租户预算
- `costActualJson` 是否已生成

## 6. 日志检索

```http
GET /api/v1/pipeline/runs/{runId}/logs/search?q=...
```

归档日志：

```text
maas-artifacts/pipeline-runs/{tenant}/{runId}/logs/...
```

运行详情页提供“恢复归档”。

```http
POST /api/v1/pipeline/runs/{runId}/logs/restore
```

## 7. 可选生产化能力

开源默认：

- 单副本 Executor
- 审批关闭
- 成本单价为 0
- 监控栈不启动

按需启用：

- 多副本：`docker compose -f docker-compose.yml -f docker-compose.pipeline-ha.yml --profile pipeline-ha up -d`；多个副本共享 PostgreSQL/Redis，租约自动互斥。单机默认不启用。
- 成本：配置 `MAAS_PIPELINE_GPU_HOURLY_CNY` 等单价后生效。
- 监控/告警：`docker compose -f deploy/monitoring/docker-compose.monitoring.yml up -d`。

## 8. 恢复与 HA

- Executor 多副本通过数据库租约互斥
- 重启后 QUEUED 运行自动恢复
- 运行中租约过期后可接管
- 日志/通知失败不改变运行状态

## 9. 模板版本与跨租户共享

- 模板更新自动递增 `version`。
- `visibility`：
  - `PRIVATE`：仅创建人
  - `TENANT`：同租户
  - `GLOBAL`：所有租户只读可见，仅平台管理员可创建/修改

## 10. 队列优先级与并发容量

- 创建运行时传 `priority`（0–100），越大越先领取。
- `MAAS_PIPELINE_EXECUTOR_MAX_CONCURRENT`：单副本并发数，默认 `1`，最大 `32`。
- 多副本总容量 = 副本数 × 单副本并发数。

## 11. 定时/Webhook 触发

先在 `/pipeline/new` 定义流水线并点击“保存流水线”（保存到 `pipeline_template` 的完整运行配置），再创建引用它的触发器：

```http
POST /api/v1/pipeline/triggers
{
  "name": "nightly-train",
  "type": "CRON",
  "cronExpr": "0 0 2 * * *",
  "pipelineId": "123"
}
```

- 触发器保存 `pipeline_id` 和创建时的配置快照；运行使用快照，避免流水线后续修改影响既有自动化。
- 旧版 `config` 内联方式仍兼容，但新 UI 只展示“选择已定义流水线”。

Webhook 调用：

```http
POST /api/v1/pipeline/triggers/webhook/{token}
```

- Cron 使用 Spring 6 段格式：秒 分 时 日 月 周。
- Webhook 令牌不可猜测；创建响应返回。
- 触发后自动创建运行、预检并启动；`BLOCK` 时保留预检失败现场。
- UI 入口：`/pipeline/triggers`。

## 12. 故障演练

见 `docs/ref/pipeline-drills.md`。

## 13. 详情日志协议

REST：

```http
GET /api/v1/pipeline/runs/{runId}/logs
GET /api/v1/pipeline/runs/{runId}/logs/search?q=error
```

SSE `data` 为 JSON：

```json
{"seq":"1","stageKey":"TRAINING","line":"...","createdAt":"2026-11-11T02:22:53.23623+08:00"}
```

- 检索大小写不敏感；
- 前端日志时间按 `createdAt` 展示；
- 断线重连使用最后一条 `seq`。

## 14. 成本与重试

- 成本按阶段事件有效执行时间计算，排队/重试等待不计费。
- 失败运行显示“预估成本”；历史运行首次打开详情时自动重算。
- `POST /api/v1/pipeline/runs/{runId}/rerun` 复制为新运行，自动预检，不受原运行重试上限限制。

## 15. 阶段节点

- `pipeline_stage.node_id` 记录阶段实际执行节点。
- 训练节点取 `targetNodeId/engineJobId`，推理节点取端点 `nodeName`。
- 平台服务阶段（基座/数据集/制品）节点为空，不代表异常。
