[简体中文](./06-build-images.md) | [English](./06-build-images.en.md)

# 06 构建与镜像

> 覆盖：Maven 依赖、基础镜像、BuildKit、多架构、registry、构建缓存。
> 返回：[FAQ 索引](./README.md)

## 6.1 `docker/dockerfile:1` 拉取失败

**现象**

```text
failed to resolve source metadata for docker.io/docker/dockerfile:1
```

**根因**

Docker Hub 不可达。不是项目 Dockerfile 问题。

**处置**

见 [02 网络与镜像源](./02-network-registry.md)。

验证：

```bash
docker pull docker/dockerfile:1
docker pull maven:3.9-eclipse-temurin-17
```

## 6.2 Maven 依赖镜像构建失败

```bash
bash deploy/scripts/build-maven-deps.sh --tag 0.2.0
```

常见原因：

- Maven 镜像源不可达。
- 磁盘不足。
- 网络中断。
- 基础镜像拉取失败。

检查：

```bash
docker images | grep maven-deps
docker system df
```

更换 Maven 源：

```bash
MAVEN_MIRROR_URL=https://repo1.maven.org/maven2 \
  bash deploy/scripts/build-maven-deps.sh --tag 0.2.0
```

## 6.3 CPU 运行时基础镜像构建失败

```bash
bash deploy/scripts/build-base.sh --vendor cpu --tag 0.2.0
```

常见原因：

- `python:3.12-slim` 拉取失败。
- apt / pip 源不可达。
- 磁盘不足。

检查：

```bash
docker images | grep 'maas/flavor'
```

## 6.4 Java 服务构建慢 / 失败

```bash
cd deploy/docker-compose
docker compose --env-file .env.quickstart \
  -f docker-compose.yml -f docker-compose.quickstart.yml \
  build maas-gateway admin-service model-service
```

如果提示 `MAVEN_DEPS_IMAGE` 缺失：

```bash
bash deploy/scripts/build-maven-deps.sh --tag 0.2.0
```

## 6.5 BuildKit 构建缓存

清理：

```bash
docker builder prune
```

查看：

```bash
docker system df
```

注意：清理后下一次构建会变慢。

## 6.6 多架构构建失败

占位：

```text
待补充：
- buildx / binfmt
- QEMU
- buildkitd
- registry push 权限
- ARM64 基础镜像
```

参考：[multi-arch-build.md](../multi-arch-build.md)。

## 6.7 registry 登录失败

**现象**

```text
unauthorized: authentication required
denied: requested access to the resource is denied
```

**处置**

```bash
docker login <registry>
```

GitHub Container Registry：

```bash
echo "$CR_PAT" | docker login ghcr.io -u <username> --password-stdin
```

不要把 Token 写入脚本或提交到仓库。

## 6.8 构建过程 OOM

**现象**

- buildkit 容器被 OOMKilled。
- Java 编译中途退出。
- Docker Desktop 卡死。

**处置**

- 减少并发构建服务数量。
- 增加 Docker Desktop 内存。
- 关闭其他占内存程序。
- 使用 Linux 构建机。

分批构建：

```bash
docker compose --env-file .env.quickstart \
  -f docker-compose.yml -f docker-compose.quickstart.yml \
  build maas-gateway
```

## 6.9 镜像拉取 416 / Range 失败

**现象**

```text
416 Requested range not satisfiable
```

常见于大镜像续传、内置 registry 或中断后的重试。

**处置**

- 重新拉取。
- 清理本地未完成镜像层。
- 检查内置 registry 的上传会话。
- 降低并发拉取。

占位：

```text
待补充：
- 内置 registry 版本
- 断点续传
- 分块大小
```

## 6.10 离线构建（占位）

```text
待补充：
- 离线基础镜像
- Maven 本地仓库
- pip wheel
- npm 缓存
- 镜像 tar 导入
```

## 6.11 私有 CA registry（占位）

```text
待补充：
- CA 注入
- containerd 配置
- Docker Desktop 信任
- buildx builder 信任
```

## 相关

- [02 网络与镜像源](./02-network-registry.md)
- [03 磁盘与资源](./03-disk-resources.md)
- [07 运行与恢复](./07-runtime-recovery.md)

## 6.12 无法解析上游镜像 digest

**现象**

```text
无法解析上游镜像 digest: docker.io/curlimages/curl:latest
```

重试两次后失败。

**根因**

平台 `image-service` 是独立 Java HTTP 客户端，**不会读取 Docker Desktop 的 registry-mirrors**。

Docker Desktop 能拉取镜像，不代表 image-service 能访问 Docker Hub。

**修复**

默认应直连 Docker Hub。中国网络才需要配置镜像源。

启动时指定：

```bash
bash deploy/scripts/quickstart.sh --china-mirror
# 或
bash deploy/scripts/quickstart.sh --mirror https://your-mirror.example.com
```

也可以用 `.env.quickstart`：

```env
MAAS_IMAGE_SOURCES_DOCKER_IO=https://docker.m.daocloud.io
MAAS_IMAGE_PULL_PLATFORMS=linux/amd64
```

然后重建 image-service：

```bash
cd ~/ai-maas/deploy/docker-compose

docker compose --env-file .env.quickstart \
  -f docker-compose.yml -f docker-compose.quickstart.yml \
  up -d --no-deps --force-recreate image-service
```

验证：

```bash
docker compose --env-file .env.quickstart \
  -f docker-compose.yml -f docker-compose.quickstart.yml config \
  | grep MAAS_IMAGE_SOURCES_DOCKER_IO
```

然后重新拉取小镜像，例如 `curlimages/curl:latest` 或 `busybox:1.36`。

**注意**

- 镜像源可用性会变化，可替换为其他 Docker Hub 代理。
- 只设置 Docker Desktop 的 mirror 不够。
- 私有 registry / GHCR 需要单独配置。
