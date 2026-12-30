[简体中文](./ARCHITECTURE.zh-CN.md) | [English](./ARCHITECTURE.md)

# OpenMaas 架构

OpenMaas 是一个自托管、基座模型无关的模型训练、推理、评测与治理平台。

![OpenMaas 部署与运行拓扑](./docs/public-assets/readme/openmaas-runtime-topology.zh.svg)

拓扑覆盖单机 Compose、管理面/运行时分离部署与 Helm/K8s；管理面通过 Runtime Hub 与 Python 运行时建立 WebSocket 通道，运行时按节点与算力资源编排。

## 主要分层

- `maas-web`：运维控制台与模型体验 UI。
- `maas-gateway`：REST/WebSocket 入口、认证、路由与限流。
- `maas-services`：采用 COLA 分层风格的 Java 业务服务。
- `runtimes`：Python 拉取器、训练器、推理 Worker、压缩器与数据集运行时。
- `deploy`：Docker Compose、Helm、节点/运行时部署与镜像清单。

## 数据面与控制面

- PostgreSQL 存储服务元数据。
- Silo（MinIO 兼容对象存储）存储模型文件、数据集、模型制品与应用输出。
- Redis 提供缓存、会话与事件。
- Nacos 提供服务发现与配置。
- WebSocket 运行时 Hub 连接控制面服务与 Python Worker。

## 文档

公开文档维护在 OpenMaas 文档站。本源码仓库仅保留最简的架构与启动文档。

## 安全边界

管理面、Docker socket、运行时 Worker、镜像仓库与对象存储属于可信基础设施。在未启用 TLS、认证和网络限制的情况下，不要将它们直接暴露到公网。
