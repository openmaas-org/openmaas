[English](./pipeline-operations-runbook.en.md) | [简体中文](./pipeline-operations-runbook.md)

# AI Pipeline Operations Runbook

> Related: ADR-0027, `docs/records/platform/2026-11-10-pipeline-p2-resource-cost.md`

## 1. Key Metrics

pipeline-service:

```text
GET /actuator/prometheus
```

Metrics:

```text
maas_pipeline_runs_total{status="SUCCEEDED|FAILED|CANCELLED"}
maas_pipeline_stage_failed_total{stage="..."}
maas_pipeline_lease_reclaimed_total
```

## 2. Run Stuck in QUEUED

Check:

```bash
TOKEN=$(cat /tmp/opencode/maas_token)
curl -s -H "Authorization: Bearer $TOKEN" \
  'http://localhost:18080/api/v1/pipeline/runs?status=QUEUED&page=1&size=20'
```

SQL:

```sql
select run_id,status,available_at,lease_owner,lease_until
from pipeline.pipeline_run
where status='QUEUED';
```

Handling:

- Confirm `MAAS_PIPELINE_EXECUTOR_ENABLED=true`
- Restart pipeline-service
- Check the DB lease and `available_at`

## 3. Lease Lost

```sql
select run_id,status,lease_owner,lease_until,lease_attempt,max_lease_attempts
from pipeline.pipeline_run
where status='RUNNING';
```

- After `lease_until` expires, other replicas can take over
- Exceeding `max_lease_attempts` automatically transitions to FAILED
- View logs:

```bash
docker logs -f maas-pipeline-service | grep 'PIPELINE LEASE'
```

## 4. Approval Stuck (Optional)

Approval is disabled by default. It is only enabled when `MAAS_PIPELINE_APPROVAL_ENABLED=true`.

```sql
select run_id,approval_status,approval_level,approval_required,created_at
from pipeline.pipeline_run
where approval_status='PENDING';
```

- Timeout reminder: `MAAS_PIPELINE_APPROVAL_TIMEOUT_HOURS`
- Check cost center approval rules:

```text
/pipeline/cost-centers
```

## 5. Budget Anomalies

```text
GET /api/v1/pipeline/budgets/summary?periodMonth=yyyy-MM
```

Check:

- Project budget
- Parent department budget
- Tenant budget
- Whether `costActualJson` has been generated

## 6. Log Search

```http
GET /api/v1/pipeline/runs/{runId}/logs/search?q=...
```

Archived logs:

```text
maas-artifacts/pipeline-runs/{tenant}/{runId}/logs/...
```

The run detail page provides "Restore Archive".

```http
POST /api/v1/pipeline/runs/{runId}/logs/restore
```

## 7. Optional Production Capabilities

Open-source defaults:

- Single-replica Executor
- Approval disabled
- Cost unit price is 0
- Monitoring stack not started

Enable on demand:

- Multi-replica: `docker compose -f docker-compose.yml -f docker-compose.pipeline-ha.yml --profile pipeline-ha up -d`; multiple replicas share PostgreSQL/Redis, and leases mutually exclude automatically. Disabled by default on a single machine.
- Cost: effective after configuring unit prices such as `MAAS_PIPELINE_GPU_HOURLY_CNY`.
- Monitoring/Alerting: `docker compose -f deploy/monitoring/docker-compose.monitoring.yml up -d`.

## 8. Recovery and HA

- Executor multi-replicas are mutually excluded via database leases
- QUEUED runs recover automatically after restart
- RUNNING leases can be taken over after expiration
- Log/notification failures do not change run state

## 9. Template Versions and Cross-Tenant Sharing

- Template updates automatically increment `version`.
- `visibility`:
  - `PRIVATE`: Creator only
  - `TENANT`: Same tenant
  - `GLOBAL`: Read-only visible to all tenants; only platform admins can create/modify

## 10. Queue Priority and Concurrent Capacity

- Pass `priority` (0–100) when creating a run; higher values are claimed first.
- `MAAS_PIPELINE_EXECUTOR_MAX_CONCURRENT`: Per-replica concurrency, default `1`, max `32`.
- Total multi-replica capacity = replica count × per-replica concurrency.

## 11. Scheduled/Webhook Triggers

First define the pipeline at `/pipeline/new` and click "Save Pipeline" (saves the full run configuration to `pipeline_template`), then create a trigger referencing it:

```http
POST /api/v1/pipeline/triggers
{
  "name": "nightly-train",
  "type": "CRON",
  "cronExpr": "0 0 2 * * *",
  "pipelineId": "123"
}
```

- The trigger stores `pipeline_id` and a configuration snapshot at creation time; runs use the snapshot, preventing later pipeline modifications from affecting existing automations.
- The legacy inline `config` approach remains compatible, but the new UI only shows "Select a defined pipeline".

Webhook invocation:

```http
POST /api/v1/pipeline/triggers/webhook/{token}
```

- Cron uses Spring's 6-field format: seconds minutes hours day month week.
- Webhook tokens are unguessable; returned in the create response.
- After triggering, a run is automatically created, prechecked, and started; on `BLOCK` the precheck failure evidence is preserved.
- UI entry: `/pipeline/triggers`.

## 12. Fault Drills

See `docs/ref/pipeline-drills.md`.

## 13. Detail Log Protocol

REST:

```http
GET /api/v1/pipeline/runs/{runId}/logs
GET /api/v1/pipeline/runs/{runId}/logs/search?q=error
```

SSE `data` is JSON:

```json
{"seq":"1","stageKey":"TRAINING","line":"...","createdAt":"2026-11-11T02:22:53.23623+08:00"}
```

- Search is case-insensitive;
- The frontend displays log time by `createdAt`;
- Reconnecting after a disconnect uses the last `seq`.

## 14. Cost and Retry

- Cost is calculated from the effective execution time of stage events; queue/retry waiting is not billed.
- Failed runs show "Estimated Cost"; historical runs are automatically recalculated the first time the detail page is opened.
- `POST /api/v1/pipeline/runs/{runId}/rerun` copies to a new run, runs precheck automatically, and is not subject to the original run's retry limit.

## 15. Stage Nodes

- `pipeline_stage.node_id` records the node where the stage actually executed.
- Training nodes take `targetNodeId/engineJobId`; inference nodes take the endpoint `nodeName`.
- Platform service stages (base model/dataset/artifact) have an empty node, which does not indicate an anomaly.
