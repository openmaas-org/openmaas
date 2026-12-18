[简体中文](./README.zh-CN.md) | [English](./README.md)

# docs/ 导航

> 本目录是 OpenMaas 工程文档的唯一事实源，经单向发布到 `ai-maas-docs` 文档站；文档站不回写。全局文档索引与阅读守则见仓库根 `AGENTS.md`。

![OpenMaas 能力全景](./public-assets/readme/openmaas-capability-map.zh.svg)

## 首次部署入口

- [00 环境预准备](ref/deployment-faq/00-prerequisites.md) — Git、Docker / Compose 安装与启动前预检
- [Quickstart](../QUICKSTART.zh-CN.md) — 最短启动步骤与访问地址
- [部署常见问题 FAQ](ref/deployment-faq/README.md) — 首次部署高频问题与[错误信息索引](ref/deployment-faq/README.md#错误信息索引)
- [部署环境变量](ref/deploy-env.md) — `.env`、镜像源、时区与安全配置
- 高频直达：[环境预准备](ref/deployment-faq/00-prerequisites.md) · [环境与安装](ref/deployment-faq/01-environment.md) · [网络与镜像源](ref/deployment-faq/02-network-registry.md) · [配置与启动](ref/deployment-faq/04-config-startup.md) · [运行与恢复](ref/deployment-faq/07-runtime-recovery.md)

## 目录用途

| 目录 | 用途 |
|---|---|
| `docs/`（根） | **核心**：必读/权威规范与索引（见下表），以及构建配置 `checkstyle.xml` |
| `docs/plan/` | **规划**：阶段性实施计划、backlog、路线图（按主题分子目录） |
| `docs/design/` | **设计**：功能/模块详细设计、技术选型评估（评审中） |
| `docs/ref/` | **参考**：指南、手册、环境/部署说明、故障排查 |
| `docs/user-guide/` | **用户指南**：面向业务用户、算法工程师和租户操作员的多页用户手册（完整正文与截图发布到文档站，不进入公开源码仓） |
| `docs/admin-guide/` | **管理员指南**：面向平台管理员和租户管理员的治理与运维手册（完整正文与截图发布到文档站，不进入公开源码仓） |
| `docs/adr/` | 架构决策记录（ADR） |
| `docs/protocol/` | 运行时/网关等**协议契约**（schema、状态机、消息格式） |
| `docs/poc/` | 概念验证记录（结论可能不采纳） |
| `docs/test-reports/` | 测试/回归报告 |
| `docs/public-assets/` | **公开资产**：README/文档站使用的公开图片与图表（随公共发布） |
| `docs/images/` | **内部资产**：内部文档截图与配图（不随公共发布） |
| `docs/icons/` | 图标资产清单、使用规范与逐页对照（开发对账） |

## 根目录核心文档

- `coding-guideline.md` — 编码规范（务必遵守）
- `test-guideline.md` — 测试规范（务必遵守）
- `codebase-detail.md` — 源代码索引（应随时更新同步）
- `naming-convention.md` — 服务与运行时命名规范（唯一事实源）
- `DB_SCHEMA_PLAN.md` — 数据库与领域模型

## 文档双语

- `docs-i18n-policy.md` — 公开文档双语规范、优先级、命名与发布要求
- `i18n-manifest.json` — 双语文档清单与翻译状态（P0/P1）

## 常用入口

- 架构概览：[ARCHITECTURE.md](../ARCHITECTURE.zh-CN.md) — 部署与运行拓扑、主要分层与数据面
- 用户指南：文档站 [中文](https://gitee.com/solomonxu/ai-maas-docs/blob/main/docs/user-guide/README.md) / [English](https://gitee.com/solomonxu/ai-maas-docs/blob/main/docs/user-guide/README.en.md)
- 管理员指南：文档站 [中文](https://gitee.com/solomonxu/ai-maas-docs/blob/main/docs/admin-guide/README.md) / [English](https://gitee.com/solomonxu/ai-maas-docs/blob/main/docs/admin-guide/README.en.md)
- 部署常见问题：`ref/deployment-faq/README.md`
- 平台故障排查：`ref/troubleshooting.md`
- 部署环境变量：`ref/deploy-env.md`
- 多架构镜像构建：`ref/multi-arch-build.md`

## 规划子目录

- `plan/backlog.md` — 待办清单 / 差距分析
- `plan/base-model/` — 基模相关规划（收尾、扫描 UI、详情 Tab、变体卡片、健康/进度等）
- `plan/dataset/` — 数据集相关规划（收尾、详情 Tab 等）
- `plan/scan/` — 扫描相关规划（详情、容错、健壮性、时长、手动弹窗等）
- `plan/platform/` — 平台级规划（运行时、命名、节点编排、租户/管理台、助手、开源发布等）
- `plan/ui/` — 前端/交互规划（整体 UX、配额、训练生命周期等）
- `plan/training/` — 训练执行模型与运行时镜像（问题①②方案）

## 说明

- 本文档目录于 2026-10-09 重组：核心规范保留在 `docs/` 根，其余按 plan/design/ref 分类；详见 `reorg-plan.md`。
- 新增文档请归入对应子目录；核心规范变更请同步更新 `AGENTS.md` 文档索引。
