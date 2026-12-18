[English](./README.en.md) | [简体中文](./README.md)

# OpenMaas Deployment FAQ

> Applies to: OpenMaas Quickstart / Docker Compose / Windows WSL2
> Version: starting from v0.2.1
> Principle: identify the environment first, then locate by symptom; provide different solutions for the same issue by environment.

## First-time Deployment: Start Here

1. [00 Environment Prerequisites](./00-prerequisites.en.md): Git, Docker / Compose installation, permissions, disk and port preflight.
2. [Quickstart](../../../QUICKSTART.md): shortest start steps and entry points.
3. [01 Environment and Installation](./01-environment.en.md): WSL / Docker / script line endings / source placement.
4. [02 Network and Registries](./02-network-registry.en.md): Docker Hub timeouts, registry mirrors, offline import.

> See the [Error Message Index](#error-message-index) below for the full keyword index.

## Supported Environments

| Environment | Status | Entry |
|---|---|---|
| Windows 10/11 + WSL2 + Docker Desktop | Supported | Install [00 Prerequisites](./00-prerequisites.en.md) · Troubleshoot [01 Environment](./01-environment.en.md) |
| Linux + Docker Engine / Compose | Supported | Install [00 Prerequisites](./00-prerequisites.en.md) · Troubleshoot [01 Environment](./01-environment.en.md) |
| macOS + Docker Desktop | Basic steps | Install [00 Prerequisites](./00-prerequisites.en.md) · Troubleshoot [01 Environment](./01-environment.en.md) |
| Kubernetes / Helm | Placeholder | [06 Build and Images](./06-build-images.en.md) |
| Fully offline environment | Placeholder | [02 Network and Registries](./02-network-registry.en.md) |
| Podman / rootless | Placeholder | [04 Configuration and Startup](./04-config-startup.en.md) |

## Four Things to Do First

```bash
uname -a
docker version
docker compose version
docker system df
```

Additional commands for Windows PowerShell:

```powershell
wsl --list --verbose
wsl --status
```

## Category Navigation

| Category | Content |
|---|---|
| [00 Environment Prerequisites](./00-prerequisites.en.md) | Git, Docker / Compose installation, permissions, disk/memory, port and network preflight |
| [01 Environment and Installation](./01-environment.en.md) | WSL, Docker Desktop, Docker CLI, CRLF, paths |
| [02 Network and Registries](./02-network-registry.en.md) | Docker Hub, proxies, DNS, offline import, Maven, PyPI, Gitee, HF |
| [03 Disk and Resources](./03-disk-resources.en.md) | C drive, WSL VHDX, Docker data, cache, OOM |
| [04 Configuration and Startup](./04-config-startup.en.md) | `.env`, Compose, ports, passwords, profiles, permissions |
| [05 Dependencies](./05-dependencies.en.md) | PostgreSQL, MinIO, Nacos, Redis, Gateway |
| [06 Build and Images](./06-build-images.en.md) | Maven, base images, BuildKit, multi-arch, registry |
| [07 Runtime and Recovery](./07-runtime-recovery.en.md) | Startup order, health checks, restarts, database recovery |
| [08 Security and Access](./08-security-access.en.md) | Tokens, passwords, TLS, exposed ports, RBAC |
| [09 Platform Features](./09-platform-features.en.md) | Model pulling, datasets, training, inference, pipeline (placeholder) |
| [10 Appendix](./10-appendix.en.md) | Commands, error index, log collection, issue template |

## Entry Format

The same issue is split by environment:

```markdown
## Issue Title

**Applies to Versions**

**Symptom**

**Quick Diagnosis**

**Root Cause**

### Windows + WSL2
Solution

### Linux + Docker Engine
Solution

### macOS / Kubernetes / Offline Environment
Placeholder or cross-link

**Verification**

**Prevention**
```

## Error Message Index

| Error Keyword | Jump To |
|---|---|
| `failed to resolve source metadata` | [02 Network and Registries](./02-network-registry.en.md) |
| `registry-1.docker.io timeout` | [02 Network and Registries](./02-network-registry.en.md) |
| `git: command not found` | [00 Environment Prerequisites](./00-prerequisites.en.md) |
| `docker: command not found` / `docker: 'compose' is not a docker command` | [00 Environment Prerequisites](./00-prerequisites.en.md) |
| `Cannot connect to the Docker daemon` | [00 Environment Prerequisites](./00-prerequisites.en.md) |
| `docker could not be found in this WSL 2 distro` | [01 Environment](./01-environment.en.md) |
| `bad interpreter: /usr/bin/env bash^M` | [01 Environment](./01-environment.en.md) |
| `No such file or directory` | [01 Environment](./01-environment.en.md) |
| `required variable ... is missing a value` | [04 Configuration and Startup](./04-config-startup.en.md) |
| `address already in use` | [04 Configuration and Startup](./04-config-startup.en.md) |
| `Blocked request` / non-localhost 403 | [04 Configuration and Startup](./04-config-startup.en.md) |
| `OutOfMemoryError` / OOMKilled | [03 Disk and Resources](./03-disk-resources.en.md) |
| `no space left on device` | [03 Disk and Resources](./03-disk-resources.en.md) |
| `用户不存在` (change password) | [04 Configuration and Startup](./04-config-startup.en.md) |
| `relation "xxx" does not exist` | [07 Runtime and Recovery](./07-runtime-recovery.en.md) |
| `CORS` / presigned URL failure | [05 Dependencies](./05-dependencies.en.md) |
| `Connection refused` / Gateway 500 | [07 Runtime and Recovery](./07-runtime-recovery.en.md) |
| `416 Requested range not satisfiable` | [06 Build and Images](./06-build-images.en.md) |
| `无法解析上游镜像 digest` | [06 Build and Images](./06-build-images.en.md) |
| `network is unreachable` | [02 Network and Registries](./02-network-registry.en.md) |

## What to Provide Before Asking

```text
Operating system and version
WSL version
Docker / Compose version
Commands executed
Full error message
Relevant container logs
```

Please remove tokens, passwords, internal IPs, database connection strings, and object storage secrets first.

## Related Documents

- [00 Environment Prerequisites](./00-prerequisites.en.md)
- [Quickstart](../../../QUICKSTART.md)
- [Deployment Environment Variables](../deploy-env.en.md)
- [Platform Troubleshooting](../troubleshooting.en.md)
- [Multi-Architecture Image Build](../multi-arch-build.en.md)
- [MinIO Domain Access](../minio-domain-access.en.md)
- [Pipeline Operations](../pipeline-operations-runbook.en.md)
