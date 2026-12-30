[简体中文](./README.zh-CN.md) | [English](./README.md)

# OpenMaas

> **Open Model-as-a-Service** · 私有化模型训推平台 · 基座无关

OpenMaas 是面向私有化部署的模型训练、推理与治理平台。平台覆盖基座模型、数据集、训练、模型制品、推理服务、评测、模型压缩、镜像与资源治理，并通过统一的训推流水线把这些能力组织成可交付的运行。

> **当前版本**：`v0.2.1`
> **许可证**：[Apache-2.0](./LICENSE)
> **作者**：OpenMaas Team · XU Meng（许猛）

## 能力全景

![OpenMaas 能力全景](./docs/public-assets/readme/openmaas-capability-map.zh.svg)

平台将基座模型、数据集、训练、压缩、评测、制品、推理与应用组织在统一治理底座之上，覆盖从资产接入到业务交付的完整链路。

## 为什么是 OpenMaas

- **Self-hosted**：数据、模型与运行记录保留在自有环境，适合金融、法律、政务等合规敏感场景。
- **Base-model agnostic**：统一模型描述与推理后端适配，替换 Qwen、Llama、DeepSeek 等基座时不改业务代码。
- **End-to-end**：从模型拉取、数据导入、训练、制品、推理到评测，覆盖完整训推链路。
- **Pipeline as a run**：预检快照、阶段状态机、数据库租约和失败恢复，让跨服务长事务可恢复、可解释、可治理。
- **Operational governance**：租户隔离、权限、审计、GPU 资源治理、成本归集和发布门禁。

## 架构概览

![OpenMaas 部署与运行拓扑](./docs/public-assets/readme/openmaas-runtime-topology.zh.svg)

平台由 Web 控制台与 API 客户端接入，经 Spring Cloud Gateway 进入 Java 管理面与 WebSocket Runtime Hub，控制 Python 运行时与算力节点，并共享 PostgreSQL、Silo（MinIO 兼容对象存储）、Redis、Nacos 数据与中间件；支持单机 Compose、管理面/运行时分离部署以及 Helm/K8s。详细架构见 [ARCHITECTURE.md](./ARCHITECTURE.zh-CN.md)，完整文档见文档站。

## 核心能力

| 模块 | 能力 |
|---|---|
| 基座模型 | 登记、拉取、扫描、变体资产 |
| 数据集 | 导入、扫描、版本、子集、血缘 |
| 训练 | LoRA/QLoRA/全参、多范式训练、任务生命周期 |
| 模型制品 | 产物注册、晋级、Model Card、发布治理 |
| 推理服务 | 多引擎运行时、OpenAI 兼容端点、API Key |
| 评测 | 金标集、评测任务、质量门禁 |
| 模型压缩 | 量化、剪枝、蒸馏、质量报告 |
| 训推流水线 | 预检、阶段状态机、恢复、成本、审批、触发器 |
| 资源治理 | GPU 租约、队列、节点、镜像与容量视图 |
| 应用面 | Chat、Speech、Translation、Image Generation（可选） |

## 端到端模型生命周期

![OpenMaas 端到端模型生命周期](./docs/public-assets/readme/openmaas-model-lifecycle.zh.svg)

训推流水线通过预检快照、阶段状态机、失败恢复、审批与成本归集，将资产接入、研发评测、制品发布、推理体验和应用中心串联为可恢复、可治理的端到端运行。

## 技术栈

| 层 | 技术 |
|---|---|
| 后端 | Java 17 + Spring Boot 3.x + Spring Cloud Alibaba + COLA DDD |
| 运行时 | Python 3.12 + PyTorch + vLLM + llama.cpp + Transformers |
| 前端 | Vue 3 + TypeScript + Vite |
| 数据库 | PostgreSQL（database-per-service） |
| 对象存储 | Silo（MinIO 兼容） |
| 消息队列 | RocketMQ |
| 注册配置 | Nacos |
| 部署 | Docker Compose / Helm / K8s |

## 仓库结构

```text
maas-common/       Java 共享基座
maas-gateway/      Spring Cloud Gateway
maas-services/     业务微服务
runtimes/          Python 运行时与 SDK
maas-web/          Vue 3 前端
deploy/            Compose / Helm / K8s / 离线部署
docs/              技术文档、ADR、协议与运行手册
e2e/               端到端测试与流水线脚本
```

## 快速开始

> **第一次部署？** 遇到中国网络镜像拉取、WSL、端口或磁盘问题，请先看下文「首次部署必读」与 [部署常见问题 FAQ](./docs/ref/deployment-faq/README.md)。

CPU 单机体验（源码构建，不依赖内部 registry）：

```bash
git clone https://gitee.com/openmaas-org/openmaas.git
cd openmaas
bash deploy/scripts/quickstart.sh
```

启动脚本会自动检测宿主机 IP，并在结束时输出实际访问地址：

| 场景 | 桌面浏览器打开 | 说明 |
|---|---|---|
| 本机 / SSH 隧道 / IDE 端口转发 | `http://localhost:5173` | Web 登录页；远程环境推荐端口转发 |
| 局域网 / 云主机 | `http://<宿主机IP>:5173` | 需放行防火墙/安全组 5173；文件预览还需 19000 |
| Gateway API / 健康检查 | `http://<宿主机IP>:18080` | 不是 Web 登录页；健康检查 `/actuator/health` |

远程 SSH 建议端口转发（不暴露公网）：

```bash
ssh -N -L 5173:127.0.0.1:5173 -L 19000:127.0.0.1:19000 \
  -L 18080:127.0.0.1:18080 -L 19001:127.0.0.1:19001 <user>@<host>
```

仅本机访问可用 `MAAS_HOST_IP=127.0.0.1 bash deploy/scripts/quickstart.sh`；指定 IP 用 `--host-ip <IP>`。首次构建耗时较长；详细步骤见 [QUICKSTART.md](./QUICKSTART.zh-CN.md)。

### 首次部署必读

1. **环境预准备**：首次使用请先按 [00 环境预准备](./docs/ref/deployment-faq/00-prerequisites.md) 安装并验证 Git、Docker 24+、Compose v2（可运行 `bash deploy/scripts/preflight-env.sh` 一键预检）；推荐 Linux 或 Windows 11 + WSL2（仓库放在 WSL2 的 `~/`，不要放 `/mnt/c`）；建议 16 GB+ 内存、20 GB+ 可用磁盘。已安装环境的排障见 [FAQ 01 环境与安装](./docs/ref/deployment-faq/01-environment.md)。
2. **最短启动**：在仓库根目录执行 `bash deploy/scripts/quickstart.sh`（首次构建耗时较长）。
3. **中国网络下载镜像失败**：
   - 源码构建：`bash deploy/scripts/quickstart.sh --china-mirror` 或 `--mirror <url>`；
   - 预构建镜像 `--pull`（ghcr）不可达时：使用代理/镜像或离线导入，详见 [FAQ 02 网络与镜像源](./docs/ref/deployment-faq/02-network-registry.md)。
4. **成功标志**：打开 Quickstart 输出的 Web 地址（本机/隧道 `http://localhost:5173`，局域网/云主机 `http://<宿主机IP>:5173`），账号 `admin`、密码见启动脚本输出；Gateway `http://<宿主机IP>:18080` 是 API 入口（不是登录页）。
5. **遇到报错先按关键字定位**：

| 报错关键字 | 去看 |
|---|---|
| `git: command not found`、`docker: command not found`、`Cannot connect to the Docker daemon` | [FAQ 00 环境预准备](./docs/ref/deployment-faq/00-prerequisites.md) |
| `failed to resolve source metadata`、`registry-1.docker.io timeout`、`network is unreachable` | [FAQ 02 网络与镜像源](./docs/ref/deployment-faq/02-network-registry.md) |
| `docker could not be found`、`bad interpreter: ^M` | [FAQ 01 环境与安装](./docs/ref/deployment-faq/01-environment.md) |
| `required variable ... is missing`、`address already in use`、`Blocked request` / 非 localhost 403 | [FAQ 04 配置与启动](./docs/ref/deployment-faq/04-config-startup.md) |
| `no space left on device`、`OOMKilled`、`OutOfMemoryError` | [FAQ 03 磁盘与资源](./docs/ref/deployment-faq/03-disk-resources.md) |
| `relation "xxx" does not exist`、`Connection refused`、网关 500 | [FAQ 07 运行与恢复](./docs/ref/deployment-faq/07-runtime-recovery.md) |
| `无法解析上游镜像 digest`、`416` | [FAQ 06 构建与镜像](./docs/ref/deployment-faq/06-build-images.md) |

完整排障见 [部署常见问题 FAQ](./docs/ref/deployment-faq/README.md) 与 [平台故障排查](./docs/ref/troubleshooting.md)。

公共预构建 CPU 镜像（`linux/amd64`）已发布到 GHCR，可直接使用：

```bash
OPENMAAS_REGISTRY=ghcr.io/openmaas-org bash deploy/scripts/quickstart.sh --pull
```

## 支持范围与已知限制

- **默认验证路径**：Linux 单机 + CPU；完整 CPU Quickstart 已在 Ubuntu Linux 验证。
- **Windows / WSL2**：仅推荐用于最小构建或核心栈验证；完整端到端验证建议使用 Linux 机器。
- **公共预构建镜像**：已发布默认 Quickstart 的 CPU `linux/amd64` 镜像至 `ghcr.io/openmaas-org/maas/*:0.2.1`；其他架构与 GPU 镜像需按需构建。
- **CUDA / ROCm GPU**：需要对应 GPU 基础镜像与驱动环境，不在默认 CPU Quickstart 路径内。
- **可选能力**：镜像扫描器、GPU 推理、图像生成、语音、翻译、ClamAV 恶意扫描等按需启用或需要额外资源；ClamAV 默认关闭，可通过 `deploy/scripts/build-clamav.sh` 与 `deploy/scripts/clamav.sh enable --build` 手动启用。
- **ModelScope**：Quickstart 默认安装 ModelScope 依赖；如不需要可设置 `INSTALL_MODELSCOPE=false`。

GPU 推理、分离部署、Helm 与离线部署见：

- [部署环境变量](./docs/ref/deploy-env.md)
- [部署常见问题 FAQ](./docs/ref/deployment-faq/README.md)
- [多架构镜像构建](./docs/ref/multi-arch-build.md)
- [流水线运维](./docs/ref/pipeline-operations-runbook.md)

## 文档

- 工程文档唯一源：[`docs/`](./docs/)
- 文档站：[Gitee](https://gitee.com/solomonxu/ai-maas-docs) / [GitHub](https://github.com/solomonxu/ai-maas-docs)
- 用户指南：[Gitee](https://gitee.com/solomonxu/ai-maas-docs/blob/main/docs/user-guide/README.md) / [GitHub](https://github.com/solomonxu/ai-maas-docs/blob/main/docs/user-guide/README.md)
- 管理员指南：[Gitee](https://gitee.com/solomonxu/ai-maas-docs/blob/main/docs/admin-guide/README.md) / [GitHub](https://github.com/solomonxu/ai-maas-docs/blob/main/docs/admin-guide/README.md)
- 完整用户/管理员指南与截图仅在文档站维护；源码仓只保留部署与工程所需的最小文档。
- 文档站由本仓单向发布，不回写。

## 版本策略

OpenMaas 使用语义化版本：

```text
内部构建：0.2.1-dev.<yyyymmdd>.<sha>
候选版本：v0.2.1-rc.N
公开版本：v0.2.1
补丁版本：v0.2.1
功能版本：v0.3.0
```

`v0.1.0` 是早期内部骨架标签，不作为公开首发版本。

## 参与贡献

欢迎 Issue、文档改进和代码贡献。提交前请阅读 [CONTRIBUTING.md](./CONTRIBUTING.zh-CN.md)，安全问题请按 [SECURITY.md](./SECURITY.zh-CN.md) 私密报告。

## 许可

本项目使用 [Apache-2.0](./LICENSE) 许可证。第三方模型、数据集、镜像和依赖仍遵循各自许可证；第三方组件许可声明见 [THIRD_PARTY_NOTICES.md](./THIRD_PARTY_NOTICES.md)。
