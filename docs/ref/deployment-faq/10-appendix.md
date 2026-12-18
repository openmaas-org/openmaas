[简体中文](./10-appendix.md) | [English](./10-appendix.en.md)

# 10 附录

> 诊断命令、环境矩阵、错误索引、日志采集与 Issue 模板。
> 返回：[FAQ 索引](./README.md)

## 10.1 环境矩阵

| 环境 | 状态 | 备注 |
|---|---|---|
| Windows 10/11 + WSL2 Ubuntu 22.04 | 支持 | 推荐 Docker Desktop |
| Windows 10/11 原生 | 不推荐 | 使用 WSL2 |
| Linux + Docker Engine | 支持 | 推荐完整验证 |
| macOS Intel | 占位 | Docker Desktop |
| macOS Apple Silicon | 占位 | 注意 arm64 |
| Kubernetes / Helm | 占位 | 见 deploy/helm |
| 完全离线 | 占位 | 离线包/内置 registry |
| Podman | 占位 | 未验证 |

## 10.2 基础诊断命令

```bash
uname -a
docker version
docker compose version
docker context ls
docker system df
docker images | grep maas/
```

Windows PowerShell：

```powershell
wsl --list --verbose
wsl --status
fsutil volume diskfree C:
```

## 10.3 Compose 诊断

```bash
cd deploy/docker-compose

docker compose --env-file .env.quickstart \
  -f docker-compose.yml -f docker-compose.quickstart.yml ps

docker compose --env-file .env.quickstart \
  -f docker-compose.yml -f docker-compose.quickstart.yml config

docker compose --env-file .env.quickstart \
  -f docker-compose.yml -f docker-compose.quickstart.yml logs -f maas-gateway
```

## 10.4 资源诊断

```bash
df -h
free -h
docker system df
docker stats --no-stream
```

## 10.5 错误索引

| 错误关键字 | 页面 |
|---|---|
| `failed to resolve source metadata` | [02 网络与镜像源](./02-network-registry.md) |
| `registry-1.docker.io timeout` | [02 网络与镜像源](./02-network-registry.md) |
| `docker could not be found in this WSL 2 distro` | [01 环境与安装](./01-environment.md) |
| `bad interpreter: /usr/bin/env bash^M` | [01 环境与安装](./01-environment.md) |
| `No such file or directory` | [01 环境与安装](./01-environment.md) |
| `required variable ... is missing a value` | [04 配置与启动](./04-config-startup.md) |
| `address already in use` | [04 配置与启动](./04-config-startup.md) |
| `OutOfMemoryError` / `OOMKilled` | [03 磁盘与资源](./03-disk-resources.md) |
| `no space left on device` | [03 磁盘与资源](./03-disk-resources.md) |
| `relation "xxx" does not exist` | [07 运行与恢复](./07-runtime-recovery.md) |
| `CORS` / 预签名失败 | [05 依赖组件](./05-dependencies.md) |
| `Connection refused` / 网关 500 | [07 运行与恢复](./07-runtime-recovery.md) |
| `416 Requested range not satisfiable` | [06 构建与镜像](./06-build-images.md) |
| `unauthorized: authentication required` | [06 构建与镜像](./06-build-images.md) |

## 10.6 日志采集

```bash
cd deploy/docker-compose

docker compose --env-file .env.quickstart \
  -f docker-compose.yml -f docker-compose.quickstart.yml \
  logs --tail=200 maas-gateway

docker compose --env-file .env.quickstart \
  -f docker-compose.yml -f docker-compose.quickstart.yml \
  logs --tail=200 > /tmp/openmaas-logs.txt
```

提交前脱敏：

```text
Token
密码
内网 IP
数据库连接串
MinIO 密钥
```

## 10.7 Issue 模板

#### 环境

- OS:
- WSL:
- Docker:
- Compose:
- OpenMaas 版本:

#### 执行命令

```bash
...
```

#### 现象

...

#### 错误信息

```text
...
```

#### 已尝试

...

#### 日志

```text
脱敏后的关键日志
```

## 10.8 版本兼容（占位）

```text
待补充：
- Docker 版本
- Compose 版本
- WSL 版本
- Java/Python/Node 版本
- 浏览器版本
```

## 10.9 相关文档

- [Quickstart](../../../QUICKSTART.zh-CN.md)
- [部署环境变量](../deploy-env.md)
- [多架构镜像构建](../multi-arch-build.md)
- [平台故障排查](../troubleshooting.md)
