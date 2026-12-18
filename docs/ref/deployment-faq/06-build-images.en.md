[English](./06-build-images.en.md) | [简体中文](./06-build-images.md)

# 06 Build and Images

> Covers: Maven dependencies, base images, BuildKit, multi-architecture, registry, build cache.
> Back to: [FAQ Index](./README.en.md)

## 6.1 `docker/dockerfile:1` Pull Failure

**Symptom**

```text
failed to resolve source metadata for docker.io/docker/dockerfile:1
```

**Root Cause**

Docker Hub is unreachable. This is not a problem with the project's Dockerfiles.

**Resolution**

See [02 Network and Registries](./02-network-registry.en.md).

Verify:

```bash
docker pull docker/dockerfile:1
docker pull maven:3.9-eclipse-temurin-17
```

## 6.2 Maven Dependency Image Build Failure

```bash
bash deploy/scripts/build-maven-deps.sh --tag 0.2.0
```

Common causes:

- The Maven mirror is unreachable.
- Insufficient disk space.
- Network interruption.
- Base image pull failure.

Check:

```bash
docker images | grep maven-deps
docker system df
```

Switch the Maven source:

```bash
MAVEN_MIRROR_URL=https://repo1.maven.org/maven2 \
  bash deploy/scripts/build-maven-deps.sh --tag 0.2.0
```

## 6.3 CPU Runtime Base Image Build Failure

```bash
bash deploy/scripts/build-base.sh --vendor cpu --tag 0.2.0
```

Common causes:

- `python:3.12-slim` pull failure.
- apt / pip sources unreachable.
- Insufficient disk space.

Check:

```bash
docker images | grep 'maas/flavor'
```

## 6.4 Java Service Build Is Slow / Fails

```bash
cd deploy/docker-compose
docker compose --env-file .env.quickstart \
  -f docker-compose.yml -f docker-compose.quickstart.yml \
  build maas-gateway admin-service model-service
```

If it reports that `MAVEN_DEPS_IMAGE` is missing:

```bash
bash deploy/scripts/build-maven-deps.sh --tag 0.2.0
```

## 6.5 BuildKit Build Cache

Clean up:

```bash
docker builder prune
```

Check:

```bash
docker system df
```

Note: The next build will be slower after cleanup.

## 6.6 Multi-Architecture Build Failure

Placeholder:

```text
To be added:
- buildx / binfmt
- QEMU
- buildkitd
- registry push permissions
- ARM64 base images
```

Reference: [multi-arch-build.md](../multi-arch-build.en.md).

## 6.7 Registry Login Failure

**Symptom**

```text
unauthorized: authentication required
denied: requested access to the resource is denied
```

**Resolution**

```bash
docker login <registry>
```

GitHub Container Registry:

```bash
echo "$CR_PAT" | docker login ghcr.io -u <username> --password-stdin
```

Do not write tokens into scripts or commit them to the repository.

## 6.8 OOM During Build

**Symptom**

- The buildkit container is OOMKilled.
- Java compilation exits midway.
- Docker Desktop freezes.

**Resolution**

- Reduce the number of concurrent service builds.
- Increase Docker Desktop memory.
- Close other memory-intensive programs.
- Use a Linux build machine.

Build in batches:

```bash
docker compose --env-file .env.quickstart \
  -f docker-compose.yml -f docker-compose.quickstart.yml \
  build maas-gateway
```

## 6.9 Image Pull 416 / Range Failure

**Symptom**

```text
416 Requested range not satisfiable
```

Common in large image resume, embedded registries, or retries after interruption.

**Resolution**

- Pull again.
- Clean up incomplete local image layers.
- Check upload sessions in the embedded registry.
- Reduce concurrent pulls.

Placeholder:

```text
To be added:
- Embedded registry version
- Resumable downloads
- Chunk size
```

## 6.10 Offline Build (Placeholder)

```text
To be added:
- Offline base images
- Maven local repository
- pip wheels
- npm cache
- Image tar import
```

## 6.11 Private CA Registry (Placeholder)

```text
To be added:
- CA injection
- containerd configuration
- Docker Desktop trust
- buildx builder trust
```

## Related

- [02 Network and Registries](./02-network-registry.en.md)
- [03 Disk and Resources](./03-disk-resources.en.md)
- [07 Runtime and Recovery](./07-runtime-recovery.en.md)

## 6.12 Unable to Resolve Upstream Image Digest

**Symptom**

```text
无法解析上游镜像 digest: docker.io/curlimages/curl:latest
```

Fails after two retries.

**Root Cause**

The platform's `image-service` is an independent Java HTTP client and **does not read Docker Desktop's registry-mirrors**.

The fact that Docker Desktop can pull images does not mean image-service can access Docker Hub.

**Fix**

By default it should connect directly to Docker Hub. Only networks in China need a registry mirror.

Specify at startup:

```bash
bash deploy/scripts/quickstart.sh --china-mirror
# Or
bash deploy/scripts/quickstart.sh --mirror https://your-mirror.example.com
```

You can also use `.env.quickstart`:

```env
MAAS_IMAGE_SOURCES_DOCKER_IO=https://docker.m.daocloud.io
MAAS_IMAGE_PULL_PLATFORMS=linux/amd64
```

Then rebuild image-service:

```bash
cd ~/ai-maas/deploy/docker-compose

docker compose --env-file .env.quickstart \
  -f docker-compose.yml -f docker-compose.quickstart.yml \
  up -d --no-deps --force-recreate image-service
```

Verify:

```bash
docker compose --env-file .env.quickstart \
  -f docker-compose.yml -f docker-compose.quickstart.yml config \
  | grep MAAS_IMAGE_SOURCES_DOCKER_IO
```

Then try pulling a small image again, such as `curlimages/curl:latest` or `busybox:1.36`.

**Notes**

- Registry mirror availability changes; you can replace it with another Docker Hub proxy.
- Setting only the Docker Desktop mirror is not enough.
- Private registries / GHCR need to be configured separately.
