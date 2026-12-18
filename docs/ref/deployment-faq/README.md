[简体中文](./README.md) | [English](./README.en.md)

# OpenMaas 部署常见问题（FAQ）

> 适用：OpenMaas Quickstart / Docker Compose / Windows WSL2
> 版本：v0.2.1
> 原则：先判断环境，再按现象定位；同一问题按环境给出不同解法。

## 第一次部署先看这四条

1. [00 环境预准备](./00-prerequisites.md)：Git、Docker / Compose 安装、权限、磁盘与端口预检。
2. [Quickstart](../../../QUICKSTART.zh-CN.md)：最短启动步骤与访问地址。
3. [01 环境与安装](./01-environment.md)：WSL / Docker / 脚本换行符 / 源码放置位置。
4. [02 网络与镜像源](./02-network-registry.md)：Docker Hub 超时、镜像站、离线导入。

> 完整错误索引见下文 [错误信息索引](#错误信息索引)。

## 支持环境

| 环境 | 状态 | 入口 |
|---|---|---|
| Windows 10/11 + WSL2 + Docker Desktop | 支持 | 安装 [00-prerequisites](./00-prerequisites.md) · 排障 [01-environment](./01-environment.md) |
| Linux + Docker Engine / Compose | 支持 | 安装 [00-prerequisites](./00-prerequisites.md) · 排障 [01-environment](./01-environment.md) |
| macOS + Docker Desktop | 基础步骤 | 安装 [00-prerequisites](./00-prerequisites.md) · 排障 [01-environment](./01-environment.md) |
| Kubernetes / Helm | 占位 | [06-build-images](./06-build-images.md) |
| 完全离线环境 | 占位 | [02-network-registry](./02-network-registry.md) |
| Podman / rootless | 占位 | [04-config-startup](./04-config-startup.md) |

## 先做四件事

```bash
uname -a
docker version
docker compose version
docker system df
```

Windows PowerShell 补充：

```powershell
wsl --list --verbose
wsl --status
```

## 分类导航

| 分类 | 内容 |
|---|---|
| [00 环境预准备](./00-prerequisites.md) | Git、Docker / Compose 安装、权限、磁盘/内存、端口与网络预检 |
| [01 环境与安装](./01-environment.md) | WSL、Docker Desktop、Docker CLI、CRLF、路径 |
| [02 网络与镜像源](./02-network-registry.md) | Docker Hub、代理、DNS、离线导入、Maven、PyPI、Gitee、HF |
| [03 磁盘与资源](./03-disk-resources.md) | C 盘、WSL VHDX、Docker 数据、缓存、OOM |
| [04 配置与启动](./04-config-startup.md) | `.env`、Compose、端口、密码、profile、权限 |
| [05 依赖组件](./05-dependencies.md) | PostgreSQL、MinIO、Nacos、Redis、Gateway |
| [06 构建与镜像](./06-build-images.md) | Maven、基础镜像、BuildKit、多架构、registry |
| [07 运行与恢复](./07-runtime-recovery.md) | 启动顺序、健康检查、重启、数据库恢复 |
| [08 安全与访问](./08-security-access.md) | Token、密码、TLS、暴露端口、RBAC |
| [09 平台功能](./09-platform-features.md) | 模型拉取、数据集、训练、推理、流水线（占位） |
| [10 附录](./10-appendix.md) | 命令、错误索引、日志采集、Issue 模板 |

## 条目格式

同一问题按环境拆分：

```markdown
## 问题标题

**适用版本**

**现象**

**快速判断**

**根因**

### Windows + WSL2
解法

### Linux + Docker Engine
解法

### macOS / Kubernetes / 离线环境
占位或交叉链接

**验证**

**预防**
```

## 错误信息索引

| 错误关键字 | 跳转 |
|---|---|
| `failed to resolve source metadata` | [02-network-registry](./02-network-registry.md) |
| `registry-1.docker.io timeout` | [02-network-registry](./02-network-registry.md) |
| `git: command not found` | [00-prerequisites](./00-prerequisites.md) |
| `docker: command not found` / `docker: 'compose' is not a docker command` | [00-prerequisites](./00-prerequisites.md) |
| `Cannot connect to the Docker daemon` | [00-prerequisites](./00-prerequisites.md) |
| `docker could not be found in this WSL 2 distro` | [01-environment](./01-environment.md) |
| `bad interpreter: /usr/bin/env bash^M` | [01-environment](./01-environment.md) |
| `No such file or directory` | [01-environment](./01-environment.md) |
| `required variable ... is missing a value` | [04-config-startup](./04-config-startup.md) |
| `address already in use` | [04-config-startup](./04-config-startup.md) |
| `Blocked request` / 非 localhost 403 | [04-config-startup](./04-config-startup.md) |
| `OutOfMemoryError` / OOMKilled | [03-disk-resources](./03-disk-resources.md) |
| `no space left on device` | [03-disk-resources](./03-disk-resources.md) |
| `用户不存在`（修改密码） | [04-config-startup](./04-config-startup.md) |
| `relation "xxx" does not exist` | [07-runtime-recovery](./07-runtime-recovery.md) |
| `CORS` / 预签名失败 | [05-dependencies](./05-dependencies.md) |
| `Connection refused` / 网关 500 | [07-runtime-recovery](./07-runtime-recovery.md) |
| `416 Requested range not satisfiable` | [06-build-images](./06-build-images.md) |
| `无法解析上游镜像 digest` | [06-build-images](./06-build-images.md) |
| `network is unreachable` | [02-network-registry](./02-network-registry.md) |

## 提问前请提供

```text
操作系统与版本
WSL 版本
Docker / Compose 版本
执行命令
完整错误信息
相关容器日志
```

请先删除 Token、密码、内网 IP、数据库连接串和对象存储密钥。

## 相关文档

- [00 环境预准备](./00-prerequisites.md)
- [Quickstart](../../../QUICKSTART.zh-CN.md)
- [部署环境变量](../deploy-env.md)
- [平台故障排查](../troubleshooting.md)
- [多架构镜像构建](../multi-arch-build.md)
- [MinIO 域名访问](../minio-domain-access.md)
- [流水线运维](../pipeline-operations-runbook.md)
