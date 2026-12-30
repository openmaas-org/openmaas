[English](./QUICKSTART.md) | [简体中文](./QUICKSTART.zh-CN.md)

# OpenMaas Quickstart

> Goal: Start OpenMaas from source on a single CPU machine, open the Web console, and complete the first login.

## Prerequisites

> Have not installed Git, Docker, or Docker Compose yet? Complete [00 Environment Prerequisites](docs/ref/deployment-faq/00-prerequisites.en.md) first.

- Linux (fully verified) or Windows + WSL2 (recommended only for minimal build/core stack verification)
- Docker 24+
- Docker Compose v2
- Recommended: 16 GB or more memory and 20 GB or more free disk space
- The first build requires access to Maven / npm / PyPI dependency sources

## Start

Run in the repository root:

```bash
bash deploy/scripts/quickstart.sh
```

Environment preflight (`deploy/scripts/preflight-env.sh`) runs automatically before startup (Git, Docker/Compose, daemon, disk/memory, and ports); use `--skip-preflight` to skip it (not recommended for first deployment).

The script will:

1. Generate `deploy/docker-compose/.env.quickstart` and random secrets;
2. Build the Maven dependency base image `maas/maven-deps:latest`;
3. Build the CPU runtime base image `maas/flavor/cpu:latest`;
4. Start the single-machine stack using public upstream images and local builds;
5. Automatically detect the host IP and configure LAN access, Vite allowed hosts, and object storage (Silo) access settings;
6. Print local, LAN/cloud, and SSH port-forwarding entry points, plus the initial administrator password.

> Localhost only: `MAAS_HOST_IP=127.0.0.1 bash deploy/scripts/quickstart.sh`; explicit IP: `bash deploy/scripts/quickstart.sh --host-ip 192.0.2.20`.

The first build takes a while; subsequent starts reuse image layers.

### Chinese Networks and Registry Mirrors (Common on First Build)

If pulling upstream Docker Hub images fails or times out, pass a mirror when starting:

```bash
bash deploy/scripts/quickstart.sh --china-mirror
# or a custom mirror
bash deploy/scripts/quickstart.sh --mirror https://your-mirror.example.com
```

No mirror is set by default; networks outside China access Docker Hub directly. If it still fails, configure a proxy, switch mirrors, or import images offline; see [FAQ 02 Network and Registries](docs/ref/deployment-faq/02-network-registry.en.md) (Docker Hub timeouts, mirrors, offline import).

For other common failures, locate them by error keyword in the [Deployment FAQ error index](docs/ref/deployment-faq/README.en.md#error-message-index).

## Access

Quickstart automatically detects the host IP and writes it to `.env.quickstart`; the actual addresses are printed when startup completes. Common entry points:

| Scenario | Desktop browser URL | Notes |
|---|---|---|
| Local machine / SSH tunnel / IDE port forwarding | `http://localhost:5173` | Web login page; port forwarding is preferred for remote environments |
| LAN / cloud host | `http://<host-ip>:5173` | Allow 5173 in the firewall/security group; 19000 is also needed for file preview |
| Gateway API / health check | `http://<host-ip>:18080` | Not the Web login page; health check at `/actuator/health` |
| Silo console (MinIO-compatible) | `http://127.0.0.1:19001` (local) | On LAN use `http://<host-ip>:19001` |

For remote SSH / IDE, use port forwarding (no public ports exposed):

```bash
ssh -N -L 5173:127.0.0.1:5173 \
  -L 19000:127.0.0.1:19000 \
  -L 18080:127.0.0.1:18080 \
  -L 19001:127.0.0.1:19001 <user>@<host>
```

In VS Code Remote / cloud IDE, forward the same ports in the Ports panel.

```text
Account:  admin
Password: printed by the startup script
```

Do not expose `18080/19000/19001` directly to the public Internet; use TLS/reverse proxy for public access. See [FAQ 04 Non-localhost Access](docs/ref/deployment-faq/04-config-startup.en.md#431-non-localhost-access) and [FAQ 08 Security and Access](docs/ref/deployment-faq/08-security-access.en.md).

## Stop

```bash
cd deploy/docker-compose
docker compose --env-file .env.quickstart \
  -f docker-compose.yml -f docker-compose.quickstart.yml down
```

Data is preserved; `docker_data/` is not deleted.
If you need to completely clean up local data, confirm before deleting that directory.

## Windows 10 Minimal Build Verification

Do not run the full Quickstart directly on low-resource machines. WSL2 is recommended:

```text
Windows 10 + WSL2 + Docker Desktop
Place the repository in ~/ai-maas under WSL2, not in /mnt/c
Move the Docker Desktop disk image location to a drive with more space
Recommended WSL2 memory: 8 GB (minimal build) or 10 GB (core stack)
```

First verify the environment and disk space:

```bash
docker version
docker compose version
df -h
```

Run the minimal verification:

```bash
cd ~/ai-maas
bash deploy/scripts/verify-build-minimal.sh
```

By default, only the following are built:

```text
maas-gateway
admin-service
model-service
```

It also verifies that the Java images can start.

To additionally verify the Python runtime:

```bash
OPENMAAS_BUILD_RUNTIME=1 bash deploy/scripts/verify-build-minimal.sh
```

This script does not start the full 30-container platform. Full end-to-end verification should use a Linux machine.

### Core Stack Verification

When you need to verify login and the frontend:

```bash
bash deploy/scripts/verify-core-stack.sh
```

By default, it starts 12 core containers and does not start training/inference/image/speech/translation workers.

8 GB WSL requires explicitly allowing low memory:

```bash
OPENMAAS_ALLOW_LOW_MEMORY=1 bash deploy/scripts/verify-core-stack.sh
```

With 10 GB WSL, run directly. To stop:

```bash
bash deploy/scripts/verify-core-stack.sh --down
```

Verify base models, datasets, and images in batches:

```bash
bash deploy/scripts/verify-pull-batches.sh model
bash deploy/scripts/verify-pull-batches.sh dataset
bash deploy/scripts/verify-pull-batches.sh image
```

Check status or stop batch services:

```bash
bash deploy/scripts/verify-pull-batches.sh status
bash deploy/scripts/verify-pull-batches.sh down
```

P0 feature batches:

```bash
# After changing the password for the first time, override the initial password with MAAS_PASS
MAAS_PASS='current admin password' bash deploy/scripts/verify-feature-batches.sh inference
MAAS_PASS='current admin password' bash deploy/scripts/verify-feature-batches.sh eval
bash deploy/scripts/verify-feature-batches.sh file
bash deploy/scripts/verify-feature-batches.sh restart-prepare
# Manually run wsl --shutdown, then start Docker Desktop
bash deploy/scripts/verify-feature-batches.sh restart-verify
```

Object storage (Silo) uses a fixed tag, which is prechecked before starting the core stack (use the standard image only, not distroless; the healthcheck relies on curl):

```bash
docker pull pgsty/silo:RELEASE.2026-12-16T00-00-00Z
```

If it is rejected by the mirror site, configure a proxy, switch mirror sources, or import offline; do not bypass this with `latest`.

## Using Public Prebuilt Images

Public prebuilt CPU images (`linux/amd64`) are available on GHCR, so the source build can be skipped:

```bash
OPENMAAS_REGISTRY=ghcr.io/openmaas-org \
  bash deploy/scripts/quickstart.sh --pull
```

Image paths are uniformly:

```text
<registry>/maas/<component-name>:<version>
```

If ghcr is unreachable on Chinese networks, configure a proxy/mirror, use an accessible registry (keeping the `maas/<component-name>:<version>` path), or import images offline; see [FAQ 02 Network and Registries](docs/ref/deployment-faq/02-network-registry.en.md).

## Optional Security Capability: ClamAV

ClamAV is disabled by default: it is not built, started, or pulled. Default scanning still runs built-in pickle/ONNX checks, but reports `sandbox=unavailable`; this is not a complete malware scan.

- Build only: `bash deploy/scripts/build-clamav.sh`
- One-click build and enable for an existing stack: `bash deploy/scripts/clamav.sh enable --build`
- One-click build and enable for a fresh deployment: `bash deploy/scripts/quickstart.sh --with-clamav`
- Enable with an existing image only: `bash deploy/scripts/clamav.sh enable`
- Disable: `bash deploy/scripts/clamav.sh disable`; status: `bash deploy/scripts/clamav.sh status`
- Multi-arch build (requires a registry): `bash deploy/scripts/build-clamav.sh --platform linux/amd64,linux/arm64 --registry ghcr.io/openmaas-org --push --tag 0.2.1`
- Build-time `freshclam` requires network access; for offline builds use `--skip-freshclam` with a preloaded database.

## Maintainers Publishing Images

Complete the local Quickstart build first, then log in to the target registry:

```bash
docker login ghcr.io
OPENMAAS_REGISTRY=ghcr.io/openmaas-org \
  bash deploy/scripts/publish-images.sh
```

You can first use `--dry-run` to check the list of images to push.

## Notes

- CPU mode by default; optional applications such as GPU inference, image generation, speech, and translation are not enabled.
- `image-scanner` is not started by default; use `--profile scanner` when needed.
- By default, ModelScope dependencies are installed when building `model-puller`; if not needed, set `INSTALL_MODELSCOPE=false`.
- It does not depend on an internal registry or fixed internal IPs.
- Public prebuilt images (`linux/amd64`) are published under `ghcr.io/openmaas-org`; switch to pull mode to reduce the first build time. Other architectures and GPU images must be built on demand.

## Troubleshooting

For deployment, Docker Hub, WSL, disk, port, object storage (Silo), and other issues, see:

- [Deployment FAQ](docs/ref/deployment-faq/README.en.md)
- [Platform Troubleshooting](docs/ref/troubleshooting.en.md)

## Manual Equivalent Commands

```bash
cd deploy/docker-compose
bash ../../deploy/scripts/quickstart.sh --dry-run  # Generate .env.quickstart and validate
bash ../../deploy/scripts/build-maven-deps.sh --tag 0.2.0
bash ../../deploy/scripts/build-base.sh --vendor cpu --tag 0.2.0
docker compose --env-file .env.quickstart \
  -f docker-compose.yml -f docker-compose.quickstart.yml up -d --build
```
