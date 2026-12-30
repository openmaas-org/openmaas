[English](./05-dependencies.en.md) | [简体中文](./05-dependencies.md)

# 05 Dependencies

> Covers: PostgreSQL, Silo (MinIO-compatible object storage), Nacos, Redis, Gateway, image-scanner, ClamAV.
> Back to: [FAQ Index](./README.en.md)

## 5.1 PostgreSQL Initialization Failure

**Symptom**

- Services report `relation "xxx" does not exist` after startup.
- Logs show successful connections, but business tables are missing.
- Frontend menu data fails to load.

**Check**

```bash
cd deploy/docker-compose
docker compose --env-file .env.quickstart ps postgres
docker logs maas-postgres
docker exec -it maas-postgres psql -U maas -d maas -c '\dn'
```

**Common Causes**

- The wrong Compose overlay was used.
- The data directory was replaced with an empty volume.
- The initialization SQL did not finish executing.
- Connected to a different PostgreSQL instance.

**Strictly Prohibited**

Do not apply the E2E overlay on top of the daily environment:

```bash
# Prohibited
docker compose -f docker-compose.yml -f docker-compose.e2e.yml up -d
```

E2E must use a separate project name:

```bash
docker compose -p maas-e2e -f docker-compose.yml -f docker-compose.e2e.yml up -d
```

For detailed records, see [troubleshooting.md](../troubleshooting.en.md).

### Linux / WSL2 Check

```bash
docker inspect maas-postgres --format '{{range .Mounts}}{{println .Type .Source .Destination}}{{end}}'
```

### macOS / External PostgreSQL

Placeholder.

## 5.2 Object Storage (Silo, MinIO-Compatible) Presigned URL Failure / File Preview Failure / CORS

**Symptom**

- Upload succeeds but preview fails.
- The browser console reports CORS.
- Presigned URLs point to `minio:9000` (Silo-compatible service name) or an internal address.

**Root Cause**

`MINIO_PUBLIC_ENDPOINT` must be an address reachable by the browser, and must not be a container name.

**Local Quickstart**

```env
MINIO_PUBLIC_ENDPOINT=http://127.0.0.1:19000
MINIO_SERVER_URL=http://127.0.0.1:19000
MINIO_BROWSER_REDIRECT_URL=http://127.0.0.1:19001
MINIO_API_CORS_ALLOW_ORIGIN=http://localhost:5173,http://127.0.0.1:5173
```

Restart after modifying:

```bash
docker compose --env-file .env.quickstart \
  -f docker-compose.yml -f docker-compose.quickstart.yml \
  up -d --force-recreate minio
```

**LAN / VPN**

Change it to a host IP or domain accessible by the browser, for example:

```env
MINIO_PUBLIC_ENDPOINT=http://minio.example.com:19000
```

Also add the Web origin to CORS.

### Object Storage (Silo) Image Rejected by the Registry Mirror

`Quickstart` uses a pinned image:

```text
pgsty/silo:RELEASE.2026-12-16T00-00-00Z
```

If you see:

```text
error from registry: denied
```

A pinned tag cannot bypass a registry denial; you need to:

- Configure a Docker Desktop proxy;
- Switch to a registry mirror that supports `pgsty/silo`;
- Run `docker save` in an accessible environment and then `docker load` offline;
- Use external S3-compatible storage.

Verify:

```bash
docker pull pgsty/silo:RELEASE.2026-12-16T00-00-00Z
```

### Kubernetes / External S3

Placeholder:

```text
- External S3-compatible storage
- Presigned Host
- Ingress / TLS
```

## 5.3 Nacos Slow Startup / Service Registration Failure

**Check**

```bash
docker logs maas-nacos
curl -f http://localhost:18848/nacos
```

**Common Causes**

- Insufficient memory.
- Port conflict.
- Database not ready.
- Services starting too early.

## 5.4 Redis Connection Failure

```bash
docker exec maas-redis redis-cli ping
```

Expected:

```text
PONG
```

Check:

- `REDIS_HOST` / `REDIS_PORT`.
- Whether the containers are on the same network.
- Whether the password configuration is consistent.

## 5.5 Gateway 500 / Network Error

Check the gateway logs first:

```bash
docker compose --env-file .env.quickstart \
  -f docker-compose.yml -f docker-compose.quickstart.yml \
  logs -f maas-gateway
```

If logs show an old container IP:

```text
Connection refused: /172.24.0.x:8082
```

Recreate the gateway:

```bash
docker compose --env-file .env.quickstart \
  -f docker-compose.yml -f docker-compose.quickstart.yml \
  up -d --no-deps --force-recreate maas-gateway
```

See also [07 Runtime and Recovery](./07-runtime-recovery.en.md).

## 5.6 image-scanner Startup Failure

Quickstart does not start `image-scanner` by default.

Prerequisites for enabling:

```text
- maas/image-scanner:0.2.0 is built
- Trivy database is accessible
- Sufficient disk space
```

Placeholder:

```text
- Offline Trivy DB
- Private registry scanning
- SBOM / certificates
```

## 5.7 ClamAV Slow Startup (Optional)

ClamAV is disabled by default; after enabling, `security-clamd` may take time to load the virus database on first startup. Build and enable manually with `bash deploy/scripts/build-clamav.sh` + `bash deploy/scripts/clamav.sh enable`, or one-click `bash deploy/scripts/clamav.sh enable --build`; for a fresh Quickstart use `bash deploy/scripts/quickstart.sh --with-clamav`.

Check:

```bash
docker logs maas-security-clamd
bash deploy/scripts/clamav.sh status
```

Placeholder:

```text
- Offline virus database
- Large file scanning
- Memory limits
```

## 5.8 External Database / External Object Storage (Placeholder)

```text
To be added:
- External PostgreSQL
- External S3 / OSS / COS
- TLS
- Network ACL
- Credential rotation
```

## Related

- [03 Disk and Resources](./03-disk-resources.en.md)
- [06 Build and Images](./06-build-images.en.md)
- [07 Runtime and Recovery](./07-runtime-recovery.en.md)
- [troubleshooting.md](../troubleshooting.en.md)
