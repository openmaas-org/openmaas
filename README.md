# OpenMaas

> **Open Model-as-a-Service** · 私有化模型训推平台 · 基座无关

OpenMaas 是面向私有化部署的模型训练、推理与治理平台。平台覆盖基座模型、数据集、训练、模型制品、推理服务、评测、模型压缩、镜像与资源治理，并通过统一的训推流水线把这些能力组织成可交付的运行。

> **首发版本**：`v0.2.0`
> **许可证**：[Apache-2.0](./LICENSE)
> **作者**：OpenMaas Team · XU Meng（许猛）

## 为什么是 OpenMaas

- **Self-hosted**：数据、模型与运行记录保留在自有环境，适合金融、法律、政务等合规敏感场景。
- **Base-model agnostic**：统一模型描述与推理后端适配，替换 Qwen、Llama、DeepSeek 等基座时不改业务代码。
- **End-to-end**：从模型拉取、数据导入、训练、制品、推理到评测，覆盖完整训推链路。
- **Pipeline as a run**：预检快照、阶段状态机、数据库租约和失败恢复，让跨服务长事务可恢复、可解释、可治理。
- **Operational governance**：租户隔离、权限、审计、GPU 资源治理、成本归集和发布门禁。

## 架构概览

```mermaid
flowchart TB
  UI[Vue 3 Web] --> GW[Spring Cloud Gateway]
  GW --> SVC[Java services]
  SVC --> PS[pipeline-service]
  SVC --> RT[Python runtimes]
  RT --> INFRA[PostgreSQL · MinIO · Redis · Nacos]
  PS --> INFRA
  PS --> DOMAIN[Base model · Dataset · Training · Artifact · Serving · Eval]
```

详细架构见 [ARCHITECTURE.md](./ARCHITECTURE.md)，完整文档见文档站。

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

## 技术栈

| 层 | 技术 |
|---|---|
| 后端 | Java 17 + Spring Boot 3.x + Spring Cloud Alibaba + COLA DDD |
| 运行时 | Python 3.12 + PyTorch + vLLM + llama.cpp + Transformers |
| 前端 | Vue 3 + TypeScript + Vite |
| 数据库 | PostgreSQL（database-per-service） |
| 对象存储 | MinIO |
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

CPU 单机体验（源码构建，不依赖内部 registry）：

```bash
git clone https://gitee.com/openmaas-org/openmaas.git
cd openmaas
bash deploy/scripts/quickstart.sh
```

入口：

```text
Web:     http://localhost:5173
Gateway: http://localhost:18080
```

首次构建耗时较长；详细步骤见 [QUICKSTART.md](./QUICKSTART.md)。

公共预构建镜像发布后可使用：

```bash
OPENMAAS_REGISTRY=ghcr.io/solomonxu bash deploy/scripts/quickstart.sh --pull
```

## 支持范围与已知限制

- **默认验证路径**：Linux 单机 + CPU；完整 CPU Quickstart 已在 Ubuntu Linux 验证。
- **Windows / WSL2**：仅推荐用于最小构建或核心栈验证；完整端到端验证建议使用 Linux 机器。
- **公共预构建镜像**：随公开 Release 发布；镜像未发布前请使用源码构建方式启动。
- **CUDA / ROCm GPU**：需要对应 GPU 基础镜像与驱动环境，不在默认 CPU Quickstart 路径内。
- **可选能力**：镜像扫描器、GPU 推理、图像生成、语音、翻译等按需启用或需要额外资源。
- **ModelScope**：Quickstart 默认安装 ModelScope 依赖；如不需要可设置 `INSTALL_MODELSCOPE=false`。

GPU 推理、分离部署、Helm 与离线部署见：

- [部署环境变量](./docs/ref/deploy-env.md)
- [部署常见问题 FAQ](./docs/ref/deployment-faq/README.md)
- [多架构镜像构建](./docs/ref/multi-arch-build.md)
- [流水线运维](./docs/ref/pipeline-operations-runbook.md)

## 文档

- 工程文档唯一源：[`docs/`](./docs/)
- 文档站：[Gitee](https://gitee.com/solomonxu/ai-maas-docs) / [GitHub](https://github.com/solomonxu/ai-maas-docs)
- 文档站由本仓单向发布，不回写。

## 版本策略

OpenMaas 使用语义化版本：

```text
内部构建：0.2.0-dev.<yyyymmdd>.<sha>
候选版本：v0.2.0-rc.N
公开版本：v0.2.0
补丁版本：v0.2.1
功能版本：v0.3.0
```

`v0.1.0` 是早期内部骨架标签，不作为公开首发版本。

## 参与贡献

欢迎 Issue、文档改进和代码贡献。提交前请阅读 [CONTRIBUTING.md](./CONTRIBUTING.md)，安全问题请按 [SECURITY.md](./SECURITY.md) 私密报告。

## 许可

本项目使用 [Apache-2.0](./LICENSE) 许可证。第三方模型、数据集、镜像和依赖仍遵循各自许可证。
