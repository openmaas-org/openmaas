[English](./10-appendix.en.md) | [简体中文](./10-appendix.md)

# 10 Appendix

> Diagnostic commands, environment matrix, error index, log collection, and issue template.
> Back to: [FAQ Index](./README.en.md)

## 10.1 Environment Matrix

| Environment | Status | Notes |
|---|---|---|
| Windows 10/11 + WSL2 Ubuntu 22.04 | Supported | Docker Desktop recommended |
| Windows 10/11 native | Not recommended | Use WSL2 |
| Linux + Docker Engine | Supported | Recommended for full verification |
| macOS Intel | Placeholder | Docker Desktop |
| macOS Apple Silicon | Placeholder | Note arm64 |
| Kubernetes / Helm | Placeholder | See deploy/helm |
| Fully offline | Placeholder | Offline packages / embedded registry |
| Podman | Placeholder | Not verified |

## 10.2 Basic Diagnostic Commands

```bash
uname -a
docker version
docker compose version
docker context ls
docker system df
docker images | grep maas/
```

Windows PowerShell:

```powershell
wsl --list --verbose
wsl --status
fsutil volume diskfree C:
```

## 10.3 Compose Diagnostics

```bash
cd deploy/docker-compose

docker compose --env-file .env.quickstart \
  -f docker-compose.yml -f docker-compose.quickstart.yml ps

docker compose --env-file .env.quickstart \
  -f docker-compose.yml -f docker-compose.quickstart.yml config

docker compose --env-file .env.quickstart \
  -f docker-compose.yml -f docker-compose.quickstart.yml logs -f maas-gateway
```

## 10.4 Resource Diagnostics

```bash
df -h
free -h
docker system df
docker stats --no-stream
```

## 10.5 Error Index

| Error Keyword | Page |
|---|---|
| `failed to resolve source metadata` | [02 Network and Registries](./02-network-registry.en.md) |
| `registry-1.docker.io timeout` | [02 Network and Registries](./02-network-registry.en.md) |
| `docker could not be found in this WSL 2 distro` | [01 Environment and Installation](./01-environment.en.md) |
| `bad interpreter: /usr/bin/env bash^M` | [01 Environment and Installation](./01-environment.en.md) |
| `No such file or directory` | [01 Environment and Installation](./01-environment.en.md) |
| `required variable ... is missing a value` | [04 Configuration and Startup](./04-config-startup.en.md) |
| `address already in use` | [04 Configuration and Startup](./04-config-startup.en.md) |
| `OutOfMemoryError` / `OOMKilled` | [03 Disk and Resources](./03-disk-resources.en.md) |
| `no space left on device` | [03 Disk and Resources](./03-disk-resources.en.md) |
| `relation "xxx" does not exist` | [07 Runtime and Recovery](./07-runtime-recovery.en.md) |
| `CORS` / presigned URL failure | [05 Dependencies](./05-dependencies.en.md) |
| `Connection refused` / Gateway 500 | [07 Runtime and Recovery](./07-runtime-recovery.en.md) |
| `416 Requested range not satisfiable` | [06 Build and Images](./06-build-images.en.md) |
| `unauthorized: authentication required` | [06 Build and Images](./06-build-images.en.md) |

## 10.6 Log Collection

```bash
cd deploy/docker-compose

docker compose --env-file .env.quickstart \
  -f docker-compose.yml -f docker-compose.quickstart.yml \
  logs --tail=200 maas-gateway

docker compose --env-file .env.quickstart \
  -f docker-compose.yml -f docker-compose.quickstart.yml \
  logs --tail=200 > /tmp/openmaas-logs.txt
```

Redact before submitting:

```text
Token
Password
Internal IP
Database connection string
MinIO secret
```

## 10.7 Issue Template

#### Environment

- OS:
- WSL:
- Docker:
- Compose:
- OpenMaas version:

#### Commands Executed

```bash
...
```

#### Symptom

...

#### Error Message

```text
...
```

#### Already Tried

...

#### Logs

```text
Redacted key logs
```

## 10.8 Version Compatibility (Placeholder)

```text
To be added:
- Docker version
- Compose version
- WSL version
- Java/Python/Node version
- Browser version
```

## 10.9 Related Documents

- [Quickstart](../../../QUICKSTART.md)
- [Deployment Environment Variables](../deploy-env.en.md)
- [Multi-Architecture Image Build](../multi-arch-build.en.md)
- [Platform Troubleshooting](../troubleshooting.en.md)
