[简体中文](./QUICKSTART.zh-CN.md) | [English](./QUICKSTART.md)

# OpenMaas Quickstart

> 目标：在单台 CPU 机器上从源码启动 OpenMaas，打开 Web 控制台并完成首次登录。

## 前置条件

> 尚未安装 Git、Docker 或 Docker Compose？请先完成 [00 环境预准备](docs/ref/deployment-faq/00-prerequisites.md)。

- Linux（已完整验证）或 Windows + WSL2（仅建议最小构建/核心栈验证）
- Docker 24+
- Docker Compose v2
- 建议 16 GB 以上内存、20 GB 以上可用磁盘
- 首次构建需要访问 Maven / npm / PyPI 依赖源

## 启动

在仓库根目录执行：

```bash
bash deploy/scripts/quickstart.sh
```

启动前会自动运行环境预检（`deploy/scripts/preflight-env.sh`，检查 Git、Docker/Compose、daemon、磁盘/内存与端口）；如需跳过可加 `--skip-preflight`（不推荐首次部署）。

脚本会：

1. 生成 `deploy/docker-compose/.env.quickstart` 与随机密钥；
2. 构建 Maven 依赖基础镜像 `maas/maven-deps:latest`；
3. 构建 CPU 运行时基础镜像 `maas/flavor/cpu:latest`；
4. 使用公共上游镜像与本地构建启动单机栈；
5. 自动检测宿主机 IP，配置局域网访问地址与 Vite/对象存储（Silo）访问配置；
6. 输出本机、局域网/云主机与 SSH 端口转发入口，以及初始管理员密码。

> 仅本机访问：`MAAS_HOST_IP=127.0.0.1 bash deploy/scripts/quickstart.sh`；指定 IP：`bash deploy/scripts/quickstart.sh --host-ip 192.0.2.20`。

首次构建耗时较长，后续启动会复用镜像层。

### 中国网络与镜像源（首次构建常见）

若拉取 Docker Hub 上游镜像失败或超时，启动时指定镜像源：

```bash
bash deploy/scripts/quickstart.sh --china-mirror
# 或自定义镜像站
bash deploy/scripts/quickstart.sh --mirror https://your-mirror.example.com
```

默认不设置镜像源，境外网络直接访问 Docker Hub。仍失败时配置代理、换镜像源或离线导入，详见 [FAQ 02 网络与镜像源](docs/ref/deployment-faq/02-network-registry.md)（Docker Hub 超时、镜像站、离线导入）。

其他高频问题按报错关键字查 [部署 FAQ 错误索引](docs/ref/deployment-faq/README.md#错误信息索引)。

## 访问

Quickstart 会自动检测宿主机 IP 并写入 `.env.quickstart`；启动结束会打印实际地址。常见入口：

| 场景 | 桌面浏览器打开 | 说明 |
|---|---|---|
| 本机 / SSH 隧道 / IDE 端口转发 | `http://localhost:5173` | Web 登录页；远程环境优先端口转发 |
| 局域网 / 云主机 | `http://<宿主机IP>:5173` | 需放行防火墙/安全组 5173；文件预览还需 19000 |
| Gateway API / 健康检查 | `http://<宿主机IP>:18080` | 不是 Web 登录页；健康检查 `/actuator/health` |
| Silo 控制台（MinIO 兼容） | `http://127.0.0.1:19001`（本机） | 局域网直连使用 `http://<宿主机IP>:19001` |

远程 SSH / IDE 建议端口转发（不暴露公网）：

```bash
ssh -N -L 5173:127.0.0.1:5173 \
  -L 19000:127.0.0.1:19000 \
  -L 18080:127.0.0.1:18080 \
  -L 19001:127.0.0.1:19001 <user>@<host>
```

VS Code Remote / 云端 IDE 可在 Ports 面板转发同样端口。

```text
账号: admin
密码: 启动脚本输出
```

不要将 `18080/19000/19001` 直接暴露公网；公网访问请配置 TLS/反向代理。详见 [FAQ 04 非 localhost 访问](docs/ref/deployment-faq/04-config-startup.md#431-非-localhost-访问) 与 [FAQ 08 安全与访问](docs/ref/deployment-faq/08-security-access.md)。

## 停止

```bash
cd deploy/docker-compose
docker compose --env-file .env.quickstart \
  -f docker-compose.yml -f docker-compose.quickstart.yml down
```

保留数据，不删除 `docker_data/`。
如需彻底清理本地数据，确认后再删除该目录。

## Windows 10 最小构建验证

低资源机器不要直接跑完整 Quickstart。建议使用 WSL2：

```text
Windows 10 + WSL2 + Docker Desktop
仓库放 WSL2 的 ~/ai-maas，不要放 /mnt/c
Docker Desktop 磁盘镜像位置迁到空间更大的盘
WSL2 建议 8 GB（最小构建）或 10 GB（核心栈）内存
```

先确认环境和空间：

```bash
docker version
docker compose version
df -h
```

执行最小验证：

```bash
cd ~/ai-maas
bash deploy/scripts/verify-build-minimal.sh
```

默认只构建：

```text
maas-gateway
admin-service
model-service
```

并校验 Java 镜像可以启动。

额外验证 Python 运行时：

```bash
OPENMAAS_BUILD_RUNTIME=1 bash deploy/scripts/verify-build-minimal.sh
```

该脚本不会启动完整 30 容器平台。完整端到端验证建议使用 Linux 机器。

### 核心栈验证

需要验证登录和前端时：

```bash
bash deploy/scripts/verify-core-stack.sh
```

默认启动 12 个核心容器，不启动训练/推理/图像/语音/翻译 worker。

8 GB WSL 需要显式允许低内存：

```bash
OPENMAAS_ALLOW_LOW_MEMORY=1 bash deploy/scripts/verify-core-stack.sh
```

10 GB WSL 推荐直接执行。停止：

```bash
bash deploy/scripts/verify-core-stack.sh --down
```

分批验证基模、数据集、镜像：

```bash
bash deploy/scripts/verify-pull-batches.sh model
bash deploy/scripts/verify-pull-batches.sh dataset
bash deploy/scripts/verify-pull-batches.sh image
```

查看状态或停止批次服务：

```bash
bash deploy/scripts/verify-pull-batches.sh status
bash deploy/scripts/verify-pull-batches.sh down
```

P0 功能批次：

```bash
# 首次改密后用 MAAS_PASS 覆盖初始密码
MAAS_PASS='当前管理员密码' bash deploy/scripts/verify-feature-batches.sh inference
MAAS_PASS='当前管理员密码' bash deploy/scripts/verify-feature-batches.sh eval
bash deploy/scripts/verify-feature-batches.sh file
bash deploy/scripts/verify-feature-batches.sh restart-prepare
# 手动执行 wsl --shutdown，启动 Docker Desktop
bash deploy/scripts/verify-feature-batches.sh restart-verify
```

对象存储（Silo）使用固定 tag，核心栈启动前会预检（仅使用标准镜像，不要使用 distroless；healthcheck 依赖 curl）：

```bash
docker pull pgsty/silo:RELEASE.2026-12-16T00-00-00Z
```

如果被镜像站拒绝，需要配置代理、换镜像源或离线导入，不能用 `latest` 绕过。

## 使用公共预构建镜像

公共预构建镜像（CPU `linux/amd64`）已发布到 GHCR，可跳过源码构建：

```bash
OPENMAAS_REGISTRY=ghcr.io/openmaas-org \
  bash deploy/scripts/quickstart.sh --pull
```

镜像路径统一为：

```text
<registry>/maas/<组件名>:<版本>
```

中国网络如 ghcr 不可达：请配置代理/镜像，或使用可访问的镜像仓库（保持 `maas/<组件名>:<版本>` 路径）或离线导入；详见 [FAQ 02 网络与镜像源](docs/ref/deployment-faq/02-network-registry.md)。

## 可选安全能力：ClamAV

ClamAV 默认关闭：不构建、不启动、不拉取；默认扫描仍执行内置 pickle/ONNX 等检查，但 `sandbox=unavailable`，不代表完整病毒扫描通过。

- 仅构建镜像：`bash deploy/scripts/build-clamav.sh`
- 已部署栈一键构建并启用：`bash deploy/scripts/clamav.sh enable --build`
- 全新部署一键构建并启用：`bash deploy/scripts/quickstart.sh --with-clamav`
- 仅启用已有镜像：`bash deploy/scripts/clamav.sh enable`
- 停用：`bash deploy/scripts/clamav.sh disable`；查看状态：`bash deploy/scripts/clamav.sh status`
- 多架构构建（需 registry）：`bash deploy/scripts/build-clamav.sh --platform linux/amd64,linux/arm64 --registry ghcr.io/openmaas-org --push --tag 0.2.1`
- 构建期 `freshclam` 需要网络；离线可用 `--skip-freshclam` 并预置病毒库。

## 维护者发布镜像

先完成本地 Quickstart 构建，再登录目标 registry：

```bash
docker login ghcr.io
OPENMAAS_REGISTRY=ghcr.io/openmaas-org \
  bash deploy/scripts/publish-images.sh
```

可先使用 `--dry-run` 检查待推送镜像列表。

## 说明

- 默认 CPU 模式，不启用 GPU 推理、图像生成、语音、翻译等可选应用。
- 默认不启动 `image-scanner`；需要时使用 `--profile scanner`。
- 默认构建 `model-puller` 时安装 ModelScope 依赖；不需要时可设置 `INSTALL_MODELSCOPE=false`。
- 不依赖内部 registry 或固定内网 IP。
- 公共预构建镜像（`linux/amd64`）已发布到 `ghcr.io/openmaas-org`，可切换到拉取模式减少首次构建时间；其他架构与 GPU 镜像需按需构建。

## 遇到问题

部署、Docker Hub、WSL、磁盘、端口、对象存储（Silo）等问题见：

- [部署常见问题 FAQ](docs/ref/deployment-faq/README.md)
- [平台故障排查](docs/ref/troubleshooting.md)

## 手工等价命令

```bash
cd deploy/docker-compose
bash ../../deploy/scripts/quickstart.sh --dry-run  # 生成 .env.quickstart 并校验
bash ../../deploy/scripts/build-maven-deps.sh --tag 0.2.0
bash ../../deploy/scripts/build-base.sh --vendor cpu --tag 0.2.0
docker compose --env-file .env.quickstart \
  -f docker-compose.yml -f docker-compose.quickstart.yml up -d --build
```
