[简体中文](./02-network-registry.md) | [English](./02-network-registry.en.md)

# 02 网络与镜像源

> 覆盖：Docker Hub、代理、DNS、镜像加速、离线导入、Maven、PyPI、npm、HuggingFace、ModelScope、Gitee。
> 返回：[FAQ 索引](./README.md)

## 2.1 Docker Hub 拉取超时 / DNS 污染

**现象**

```text
failed to resolve source metadata for docker.io/docker/dockerfile:1
dial tcp [2a03:2880:...]:443: connectex: A connection attempt failed
Docker Desktop has no HTTPS proxy
```

**根因**

Docker Hub 在当前网络不可达或被错误解析。`2a03:2880` 往往不是 Docker Hub 的真实地址。

### Windows + Docker Desktop

方式一：代理。

```text
Settings → Resources → Proxies → Manual proxy configuration
HTTP:  http://127.0.0.1:7890
HTTPS: http://127.0.0.1:7890
```

方式二：镜像加速。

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

点击 `Apply & restart`。

验证：

```bash
docker info | grep -A5 "Registry Mirrors"
docker pull docker/dockerfile:1
docker pull maven:3.9-eclipse-temurin-17
```

### Linux + Docker Engine

编辑 `/etc/docker/daemon.json`：

```json
{
  "registry-mirrors": [
    "https://docker.m.daocloud.io"
  ]
}
```

重启：

```bash
sudo systemctl restart docker
docker info | grep -A5 "Registry Mirrors"
```

### macOS + Docker Desktop

占位：同 Windows，通过 Settings → Docker Engine 配置。

### Kubernetes / containerd

占位：通过 `registries.yaml` 配置 mirror，并同步节点镜像导入策略。

### 完全离线

占位：使用离线镜像包、`docker load`、内置 registry 或私有 Harbor。

## 2.2 镜像站可用性

可尝试：

```text
https://docker.m.daocloud.io
https://docker.1ms.run
https://docker.xuanyuan.me
```

建议一次只配置一个，先验证：

```bash
docker pull docker/dockerfile:1
docker pull maven:3.9-eclipse-temurin-17
docker pull eclipse-temurin:17-jre
```

不要只关闭 IPv6。当前问题通常是 Docker Hub 整体不可达。

## 2.3 Maven 依赖下载慢

默认构建镜像使用：

```text
https://maven.aliyun.com/repository/public
```

可覆盖：

```bash
MAVEN_MIRROR_URL=https://repo1.maven.org/maven2 \
  bash deploy/scripts/build-maven-deps.sh --tag 0.2.0
```

企业 Nexus：

```bash
MAVEN_MIRROR_URL=https://nexus.example.com/repository/maven-public/ \
  bash deploy/scripts/build-maven-deps.sh --tag 0.2.0
```

## 2.4 PyPI 下载慢

运行时基础镜像默认使用：

```text
https://mirrors.aliyun.com/pypi/simple/
```

可通过环境变量覆盖：

```bash
MAAS_PIP_INDEX_URL=https://pypi.org/simple/ \
  bash deploy/scripts/build-base.sh --vendor cpu --tag 0.2.0
```

## 2.5 npm 下载慢

`maas-web` 容器使用 `npm install`。
网络受限时可在 `maas-web/.npmrc` 配置企业 npm 源，或使用离线缓存。

占位：

```text
- npm registry
- pnpm / yarn
- 离线 node_modules
```

## 2.6 HuggingFace / ModelScope 拉取失败

默认：

```env
HF_ENDPOINT=https://hf-mirror.com
MODELSCOPE_ENDPOINT=https://modelscope.cn
```

检查：

```bash
curl -I https://hf-mirror.com
curl -I https://modelscope.cn
```

私有模型需要 Token：

```env
HF_TOKEN=
MODELSCOPE_TOKEN=
```

Token 不要提交到仓库。

## 2.7 Gitee 访问

### SSH（推荐）

```bash
ssh-keygen -t ed25519 -C "xumeng@laptop"
cat ~/.ssh/id_ed25519.pub
```

添加公钥到 Gitee：

```text
设置 → SSH 公钥
```

验证：

```bash
ssh -T git@gitee.com
git clone git@gitee.com:openmaas-org/openmaas.git
```

### HTTPS + 私人令牌

```bash
git config --global credential.helper store
git clone https://gitee.com/openmaas-org/openmaas.git
```

首次密码填私人令牌，不是登录密码。
`~/.git-credentials` 至少设置 `chmod 600`。

## 2.8 GitHub 访问

占位：

```text
- HTTPS / SSH
- 代理
- GitHub Container Registry 登录
```

## 2.9 企业代理与 CA（占位）

```text
待补充：
- HTTP_PROXY / HTTPS_PROXY / NO_PROXY
- Docker Desktop 代理
- Linux systemd docker 代理
- 企业 CA 注入
- mitmproxy 证书
```

## 2.10 镜像无法直接下载：通用离线导入

适用于：

- Docker Hub 被限流、DNS 污染或无法访问；
- 镜像站拒绝某个仓库，例如 `pgsty/silo`；
- 目标机器完全离线；
- 目标机器架构与联网机器不同。

### 常见会受影响的镜像

| 类别 | 镜像 | 用途 |
|---|---|---|
| 对象存储 | `pgsty/silo:RELEASE.2026-12-16T00-00-00Z` | Silo（MinIO 兼容）服务 |
| 数据库 | `postgres:15` | PostgreSQL |
| 缓存 | `redis:7-alpine` | Redis |
| 注册中心 | `nacos/nacos-server:v2.4.3` | Nacos |
| 运行时 | `ollama/ollama:latest` | Ollama |
| 前端 | `node:22-alpine` | Vite 开发服务器 |
| 安全（可选） | `debian:bookworm-slim` + 本地构建 | ClamAV/security-clamd 默认不启用 |
| Java 构建 | `maven:3.9-eclipse-temurin-17` | Maven 依赖镜像 |
| Java 运行 | `eclipse-temurin:17-jre` | Java 服务运行镜像 |
| Python | `python:3.12-slim` | Python 运行时基础镜像 |
| Dockerfile 前端 | `docker/dockerfile:1` | BuildKit 前端 |
| 本地 registry | `ghcr.io/project-zot/zot:v2.1.2` | zot |
| 本地 registry 回退 | `registry:3.1.2` | distribution |
| 镜像扫描 | `aquasec/trivy:latest`、`ghcr.io/anchore/syft` | 扫描工具 |
| GPU 可选 | `rocm/pytorch`、`nvidia/cuda`、`unsloth/unsloth` | GPU 运行时 |

### 通用流程

在一台能访问镜像源的机器上：

```bash
IMAGE=pgsty/silo:RELEASE.2026-12-16T00-00-00Z

docker pull --platform linux/amd64 "$IMAGE"

docker save "$IMAGE" | gzip > silo-image.tar.gz
ls -lh silo-image.tar.gz
```

把 `silo-image.tar.gz` 通过 U 盘、SCP 或内网文件服务复制到目标机器：

```bash
docker load < silo-image.tar.gz

docker image inspect pgsty/silo:RELEASE.2026-12-16T00-00-00Z >/dev/null
docker images | grep silo
```

然后启动时使用：

```bash
cd deploy/docker-compose
docker compose --env-file .env.quickstart \
  -f docker-compose.yml -f docker-compose.quickstart.yml \
  up -d --no-build minio
```

### 架构注意事项

`docker save` 只保存当前机器拉取的平台镜像。

目标机器是另一架构时，必须在目标架构机器上拉取并保存：

```bash
docker pull --platform linux/arm64 pgsty/silo:RELEASE.2026-12-16T00-00-00Z
docker save pgsty/silo:RELEASE.2026-12-16T00-00-00Z | gzip > silo-arm64.tar.gz
```

或使用 `skopeo` 复制多架构：

```bash
skopeo copy --all \
  docker://docker.io/pgsty/silo:RELEASE.2026-12-16T00-00-00Z \
  docker-archive:silo-multiarch.tar
```

### 镜像引用必须一致

Compose 使用精确镜像名。
如果保存的 tag 与 Compose 期望不同：

```bash
docker tag <已加载镜像> pgsty/silo:RELEASE.2026-12-16T00-00-00Z
```

### 平台 image-service 的镜像

`docker save/load` 只把镜像加载进 Docker daemon，不会自动进入平台 image-service 管理的 zot registry。

如果验证的是“平台拉取基础镜像”，需要把镜像推进本地 registry：

```bash
docker tag busybox:1.36 localhost:15000/public/base/os/busybox:1.36
docker push localhost:15000/public/base/os/busybox:1.36
```

或使用 `skopeo`：

```bash
skopeo copy \
  docker://docker.io/library/busybox:1.36 \
  docker://localhost:15000/public/base/os/busybox:1.36
```

然后平台使用本地 registry 引用，而不是继续访问 Docker Hub。

### Silo 示例

```bash
# 联网机器
docker pull --platform linux/amd64 \
  pgsty/silo:RELEASE.2026-12-16T00-00-00Z

docker save pgsty/silo:RELEASE.2026-12-16T00-00-00Z \
  | gzip > silo-image.tar.gz

# 离线机器
docker load < silo-image.tar.gz
docker image inspect pgsty/silo:RELEASE.2026-12-16T00-00-00Z
```

`quickstart.sh` 和 `verify-core-stack.sh` 会先检查本地镜像；本地已加载时不会强制重新拉取。

## 2.11 相关

- [01 环境与安装](./01-environment.md)
- [06 构建与镜像](./06-build-images.md)
- [10 附录](./10-appendix.md)
