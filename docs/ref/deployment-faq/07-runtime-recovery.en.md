[English](./07-runtime-recovery.en.md) | [简体中文](./07-runtime-recovery.md)

# 07 Runtime and Recovery

> Covers: Startup order, health checks, gateway, OOM, database recovery, migrations, offline nodes.
> Back to: [FAQ Index](./README.en.md)

## 7.1 Frontend Does Not Open After Startup

**Troubleshooting Order**

```bash
cd deploy/docker-compose
docker compose --env-file .env.quickstart \
  -f docker-compose.yml -f docker-compose.quickstart.yml ps
```

Gateway:

```bash
docker compose --env-file .env.quickstart \
  -f docker-compose.yml -f docker-compose.quickstart.yml \
  logs -f maas-gateway
```

Frontend:

```bash
docker compose --env-file .env.quickstart \
  -f docker-compose.yml -f docker-compose.quickstart.yml \
  logs -f maas-web
```

Common causes:

- Containers are still starting.
- Ports `18080` / `5173` are in use.
- Database initialization is not complete.
- Insufficient memory causes containers to exit.
- Docker Hub pull fails.

## 7.2 Gateway 500 / Network Error

**Symptom**

```text
Connection refused: /172.24.0.x:8082
```

Or the frontend displays:

```text
网络异常，请检查连接
```

**Root Cause**

The container IP changed after being recreated, and the gateway is still routing to the old instance.

**Resolution**

```bash
docker compose --env-file .env.quickstart \
  -f docker-compose.yml -f docker-compose.quickstart.yml \
  up -d --no-deps --force-recreate maas-gateway
```

Wait for the gateway to become healthy, then try again.

## 7.3 Containers Do Not Restart Automatically After OOM

```bash
docker inspect -f '{{.Name}} oom={{.State.OOMKilled}} policy={{.HostConfig.RestartPolicy.Name}}' \
  maas-image-service
```

Recover:

```bash
docker compose --env-file .env.quickstart \
  -f docker-compose.yml -f docker-compose.quickstart.yml \
  up -d --no-deps image-service
```

Long-term resolution:

- Increase memory.
- Check the JVM heap configuration.
- Check the container `mem_limit`.
- Avoid concurrent heavy-load tasks.

## 7.4 `relation "xxx" does not exist`

**Root Cause**

- Connected to the wrong database.
- Initialization SQL did not execute.
- The data directory was replaced with an empty volume.
- The E2E overlay was mistakenly applied.

**Check**

```bash
docker exec -it maas-postgres psql -U maas -d maas -c '\dn'
```

**Recovery**

If caused by the E2E overlay:

```bash
cd deploy/docker-compose
docker compose -f docker-compose.yml up -d --no-deps --force-recreate postgres
docker inspect maas-postgres --format '{{range .Mounts}}{{println .Type .Source .Destination}}{{end}}'
```

Strictly prohibited in the daily environment:

```bash
docker compose -f docker-compose.yml -f docker-compose.e2e.yml up -d
```

For details, see [troubleshooting.md](../troubleshooting.en.md).

## 7.5 Database Migration Failure

**Symptom**

- Service startup fails.
- Logs show Flyway migration errors.
- Version mismatch.

**Check**

```bash
docker logs maas-model-service
docker logs maas-postgres
```

**Resolution**

- Confirm that the image version matches the database version.
- Do not directly modify migrations that have already run.
- Back up before restoring the data directory.
- Read the release notes before upgrading.

## 7.6 Reset Local Data

**Warning**

This deletes local PostgreSQL, MinIO, Nacos, and Redis data.

```bash
cd deploy/docker-compose
docker compose --env-file .env.quickstart \
  -f docker-compose.yml -f docker-compose.quickstart.yml down
```

After confirmation, delete:

```text
deploy/docker-compose/docker_data/
```

Do not delete a production data directory that is still in use.

## 7.7 Node Offline

**Symptom**

```text
server rejected WebSocket connection: HTTP 429
```

Or:

```text
node-agent offline
```

**Resolution**

- Check the node-agent logs.
- Check gateway rate limiting.
- Check the bootstrap token.
- Check the control plane address.
- Clean up old rate-limit keys.

For details, see [troubleshooting.md](../troubleshooting.en.md).

## 7.8 Service Startup Order

It is recommended to wait:

```text
PostgreSQL → Nacos / Redis / MinIO → Business services → Gateway → Web
```

Quickstart is already configured with health checks and `depends_on`, but you still need to allow time for first-time initialization.

## 7.9 GPU Scheduling (Placeholder)

```text
To be added:
- NVIDIA
- AMD ROCm
- Ascend
- GPU leases
- GPU memory OOM
```


## 7.10 serving-service Health Status DOWN / Gateway 503

**Symptom**

```text
GET /api/v1/inference-capabilities -> 503
serving-service logs: Mail health check failed
```

**Root Cause**

`serving-service` is configured with email alert sending capability.
If `SPRING_MAIL_*` is not fully configured, Spring Boot Actuator's mail health indicator returns DOWN, causing `/actuator/health` to return non-200, so the Compose health check fails and the gateway cannot select the instance.

**Resolution**

Compose disables the mail health check by default:

```yaml
MANAGEMENT_HEALTH_MAIL_ENABLED: "false"
```

Recreate:

```bash
cd deploy/docker-compose
docker compose --env-file .env.quickstart \
  -f docker-compose.yml -f docker-compose.quickstart.yml \
  up -d --no-deps --force-recreate serving-service

docker compose --env-file .env.quickstart \
  -f docker-compose.yml -f docker-compose.quickstart.yml \
  up -d --no-deps --force-recreate maas-gateway
```

Verify:

```bash
docker inspect -f '{{.State.Health.Status}}' maas-serving-service
curl -s http://localhost:18080/actuator/health
```

## Related

- [05 Dependencies](./05-dependencies.en.md)
- [08 Security and Access](./08-security-access.en.md)
- [10 Appendix](./10-appendix.en.md)
