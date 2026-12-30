[English](./02-network-registry.en.md) | [简体中文](./02-network-registry.md)

# 02 Network and Registries

> Covers: Docker Hub, proxies, DNS, registry mirrors, offline import, Maven, PyPI, npm, HuggingFace, ModelScope, Gitee.
> Back to: [FAQ Index](./README.en.md)

## 2.1 Docker Hub Pull Timeout / DNS Pollution

**Symptom**

```text
failed to resolve source metadata for docker.io/docker/dockerfile:1
dial tcp [2a03:2880:...]:443: connectex: A connection attempt failed
Docker Desktop has no HTTPS proxy
```

**Root Cause**

Docker Hub is unreachable on the current network or is resolved incorrectly. `2a03:2880` is often not the real address of Docker Hub.

### Windows + Docker Desktop

Option 1: proxy.

```text
Settings → Resources → Proxies → Manual proxy configuration
HTTP:  http://127.0.0.1:7890
HTTPS: http://127.0.0.1:7890
```

Option 2: registry mirror.

```text
Settings → Docker Engine
```

```json
{
  "registry-mirrors": [
    "https://docker.m.daocloud.io"
  ]
}
```

Click `Apply & restart`.

Verify:

```bash
docker info | grep -A5 "Registry Mirrors"
docker pull docker/dockerfile:1
docker pull maven:3.9-eclipse-temurin-17
```

### Linux + Docker Engine

Edit `/etc/docker/daemon.json`:

```json
{
  "registry-mirrors": [
    "https://docker.m.daocloud.io"
  ]
}
```

Restart:

```bash
sudo systemctl restart docker
docker info | grep -A5 "Registry Mirrors"
```

### macOS + Docker Desktop

Placeholder: same as Windows, configured via Settings → Docker Engine.

### Kubernetes / containerd

Placeholder: configure the mirror via `registries.yaml`, and synchronize the node image import policy.

### Fully Offline

Placeholder: use offline image packages, `docker load`, an embedded registry, or a private Harbor.

## 2.2 Registry Mirror Availability

You can try:

```text
https://docker.m.daocloud.io
https://docker.1ms.run
https://docker.xuanyuan.me
```

It is recommended to configure only one at a time and verify first:

```bash
docker pull docker/dockerfile:1
docker pull maven:3.9-eclipse-temurin-17
docker pull eclipse-temurin:17-jre
```

Do not just disable IPv6. The current issue is usually that Docker Hub is unreachable as a whole.

## 2.3 Slow Maven Dependency Downloads

The default build image uses:

```text
https://maven.aliyun.com/repository/public
```

You can override it:

```bash
MAVEN_MIRROR_URL=https://repo1.maven.org/maven2 \
  bash deploy/scripts/build-maven-deps.sh --tag 0.2.0
```

Enterprise Nexus:

```bash
MAVEN_MIRROR_URL=https://nexus.example.com/repository/maven-public/ \
  bash deploy/scripts/build-maven-deps.sh --tag 0.2.0
```

## 2.4 Slow PyPI Downloads

The runtime base image uses by default:

```text
https://mirrors.aliyun.com/pypi/simple/
```

You can override it via an environment variable:

```bash
MAAS_PIP_INDEX_URL=https://pypi.org/simple/ \
  bash deploy/scripts/build-base.sh --vendor cpu --tag 0.2.0
```

## 2.5 Slow npm Downloads

The `maas-web` container uses `npm install`.
When the network is restricted, you can configure an enterprise npm registry in `maas-web/.npmrc`, or use an offline cache.

Placeholder:

```text
- npm registry
- pnpm / yarn
- offline node_modules
```

## 2.6 HuggingFace / ModelScope Pull Failures

Defaults:

```env
HF_ENDPOINT=https://hf-mirror.com
MODELSCOPE_ENDPOINT=https://modelscope.cn
```

Check:

```bash
curl -I https://hf-mirror.com
curl -I https://modelscope.cn
```

Private models require a token:

```env
HF_TOKEN=
MODELSCOPE_TOKEN=
```

Do not commit tokens to the repository.

## 2.7 Gitee Access

### SSH (Recommended)

```bash
ssh-keygen -t ed25519 -C "xumeng@laptop"
cat ~/.ssh/id_ed25519.pub
```

Add the public key to Gitee:

```text
Settings → SSH Public Keys
```

Verify:

```bash
ssh -T git@gitee.com
git clone git@gitee.com:openmaas-org/openmaas.git
```

### HTTPS + Personal Token

```bash
git config --global credential.helper store
git clone https://gitee.com/openmaas-org/openmaas.git
```

For the first password prompt, enter the personal token, not the login password.
Set at least `chmod 600` on `~/.git-credentials`.

## 2.8 GitHub Access

Placeholder:

```text
- HTTPS / SSH
- Proxy
- GitHub Container Registry login
```

## 2.9 Enterprise Proxy and CA (Placeholder)

```text
To be added:
- HTTP_PROXY / HTTPS_PROXY / NO_PROXY
- Docker Desktop proxy
- Linux systemd docker proxy
- Enterprise CA injection
- mitmproxy certificate
```

## 2.10 Images Cannot Be Downloaded Directly: General Offline Import

Applies to:

- Docker Hub is rate-limited, DNS-polluted, or unreachable;
- The registry mirror rejects a repository, for example `pgsty/silo`;
- The target machine is fully offline;
- The target machine architecture differs from the networked machine.

### Commonly Affected Images

| Category | Image | Purpose |
|---|---|---|
| Object storage | `pgsty/silo:RELEASE.2026-12-16T00-00-00Z` | Silo (MinIO-compatible) service |
| Database | `postgres:15` | PostgreSQL |
| Cache | `redis:7-alpine` | Redis |
| Registry | `nacos/nacos-server:v2.4.3` | Nacos |
| Runtime | `ollama/ollama:latest` | Ollama |
| Frontend | `node:22-alpine` | Vite dev server |
| Security (optional) | `debian:bookworm-slim` + local build | ClamAV/security-clamd disabled by default |
| Java build | `maven:3.9-eclipse-temurin-17` | Maven dependency image |
| Java runtime | `eclipse-temurin:17-jre` | Java service runtime image |
| Python | `python:3.12-slim` | Python runtime base image |
| Dockerfile frontend | `docker/dockerfile:1` | BuildKit frontend |
| Local registry | `ghcr.io/project-zot/zot:v2.1.2` | zot |
| Local registry fallback | `registry:3.1.2` | distribution |
| Image scanning | `aquasec/trivy:latest`, `ghcr.io/anchore/syft` | Scanning tools |
| GPU optional | `rocm/pytorch`, `nvidia/cuda`, `unsloth/unsloth` | GPU runtime |

### General Procedure

On a machine that can access the registry source:

```bash
IMAGE=pgsty/silo:RELEASE.2026-12-16T00-00-00Z

docker pull --platform linux/amd64 "$IMAGE"

docker save "$IMAGE" | gzip > silo-image.tar.gz
ls -lh silo-image.tar.gz
```

Copy `silo-image.tar.gz` to the target machine via a USB drive, SCP, or an internal file service:

```bash
docker load < silo-image.tar.gz

docker image inspect pgsty/silo:RELEASE.2026-12-16T00-00-00Z >/dev/null
docker images | grep silo
```

Then use it at startup:

```bash
cd deploy/docker-compose
docker compose --env-file .env.quickstart \
  -f docker-compose.yml -f docker-compose.quickstart.yml \
  up -d --no-build minio
```

### Architecture Notes

`docker save` only saves the platform image pulled on the current machine.

If the target machine has a different architecture, you must pull and save on a machine of the target architecture:

```bash
docker pull --platform linux/arm64 pgsty/silo:RELEASE.2026-12-16T00-00-00Z
docker save pgsty/silo:RELEASE.2026-12-16T00-00-00Z | gzip > silo-arm64.tar.gz
```

Or use `skopeo` to copy multiple architectures:

```bash
skopeo copy --all \
  docker://docker.io/pgsty/silo:RELEASE.2026-12-16T00-00-00Z \
  docker-archive:silo-multiarch.tar
```

### Image References Must Match

Compose uses exact image names.
If the saved tag differs from what Compose expects:

```bash
docker tag <loaded-image> pgsty/silo:RELEASE.2026-12-16T00-00-00Z
```

### Images for the Platform image-service

`docker save/load` only loads the image into the Docker daemon; it does not automatically enter the zot registry managed by the platform image-service.

If you are verifying "the platform pulls the base image", you need to push the image to the local registry:

```bash
docker tag busybox:1.36 localhost:15000/public/base/os/busybox:1.36
docker push localhost:15000/public/base/os/busybox:1.36
```

Or use `skopeo`:

```bash
skopeo copy \
  docker://docker.io/library/busybox:1.36 \
  docker://localhost:15000/public/base/os/busybox:1.36
```

Then the platform uses the local registry reference instead of continuing to access Docker Hub.

### Silo Example

```bash
# Networked machine
docker pull --platform linux/amd64 \
  pgsty/silo:RELEASE.2026-12-16T00-00-00Z

docker save pgsty/silo:RELEASE.2026-12-16T00-00-00Z \
  | gzip > silo-image.tar.gz

# Offline machine
docker load < silo-image.tar.gz
docker image inspect pgsty/silo:RELEASE.2026-12-16T00-00-00Z
```

`quickstart.sh` and `verify-core-stack.sh` check for the local image first; if it is already loaded locally, they will not force a re-pull.

## 2.11 Related

- [01 Environment and Installation](./01-environment.en.md)
- [06 Build and Images](./06-build-images.en.md)
- [10 Appendix](./10-appendix.en.md)
