[简体中文](./01-environment.md) | [English](./01-environment.en.md)

# 01 环境与安装

> 覆盖：Windows、WSL、Docker Desktop、Linux、Shell 脚本与路径。
> 尚未安装 Git / Docker / Compose？先看 [00 环境预准备](./00-prerequisites.md)。
> 返回：[FAQ 索引](./README.md)

## 1.1 WSL 中提示 `docker could not be found`

**现象**

```text
The command 'docker' could not be found in this WSL 2 distro.
We recommend to activate the WSL integration in Docker Desktop settings.
```

**根因**

Ubuntu 没有接入 Docker Desktop 的 WSL Integration，或 Docker Desktop 重启后集成被关闭。

### Windows + WSL2

```text
Docker Desktop
→ Settings
→ Resources
→ WSL Integration
```

开启：

```text
✅ Enable integration with my default WSL distro
✅ Ubuntu-22.04
```

点击 `Apply & restart`，关闭并重新打开 Ubuntu 终端。

验证：

```bash
which docker
docker context ls
docker info
```

预期：

```text
/usr/bin/docker
desktop-linux *
```

不要在 Ubuntu 内安装 `docker.io`，否则会和 Docker Desktop 的引擎冲突。

### Linux + Docker Engine

安装 Docker Engine 后，把用户加入 docker 组：

```bash
sudo usermod -aG docker "$USER"
newgrp docker
docker version
```

### macOS

占位：优先检查 Docker Desktop 是否已启动、`docker` 是否在 PATH。

## 1.2 WSL 默认发行版是 CentOS / WSL1

**现象**

```text
wsl --list --verbose
centos  Stopped  1
```

Docker Desktop 需要 WSL2。

### 推荐：安装 Ubuntu 22.04

```powershell
wsl --set-default-version 2
wsl --install -d Ubuntu-22.04
wsl --set-default Ubuntu-22.04
wsl --list --verbose
```

预期：

```text
Ubuntu-22.04  Running  2
docker-desktop Running 2
```

CentOS 可以保留，但不要用于构建。

### 删除旧发行版

确认没有数据后：

```powershell
wsl --unregister centos
```

该命令会删除该发行版全部数据。

## 1.3 WSL2 与 docker-desktop 的关系

```text
Ubuntu-22.04       日常开发、git、bash、docker CLI
docker-desktop     Docker Engine、镜像、容器、卷、构建缓存
```

- 代码和命令都在 Ubuntu。
- 不要进入 `docker-desktop` 开发。
- 不要手动修改 `docker-desktop` 文件。
- Docker Desktop 退出后，`docker` 命令不可用。

查看：

```powershell
wsl --list --verbose
```

```bash
docker context ls
```

## 1.4 Shell 脚本报 `bad interpreter` / `^M`

**现象**

```text
bash: ./quickstart.sh: /usr/bin/env bash^M: bad interpreter
```

**根因**

Windows 换行符 CRLF 被带进 Shell 脚本。

### Windows + WSL2

在 WSL 中重新设置并检出：

```bash
git config --global core.autocrlf input
cd ~/ai-maas
git checkout -- deploy/scripts
```

或转换：

```bash
sudo apt install -y dos2unix
dos2unix deploy/scripts/*.sh
```

### Linux

```bash
file deploy/scripts/quickstart.sh
sed -i 's/\r$//' deploy/scripts/quickstart.sh
```

### macOS

占位：使用 `dos2unix` 或 `perl -pi -e 's/\r$//'`。

## 1.5 脚本不存在或代码不是最新

**现象**

```text
bash: deploy/scripts/verify-build-minimal.sh: No such file or directory
```

**处置**

```bash
cd ~/ai-maas
git pull --ff-only
git log -1 --oneline
ls -l deploy/scripts/
```

确认当前分支和提交是否正确。

## 1.6 源码应放在哪里

### Windows + WSL2

推荐：

```text
/home/<user>/ai-maas
```

不推荐：

```text
/mnt/c/Users/<user>/ai-maas
```

WSL2 文件系统对 Docker build、npm、Maven 明显更快。

### 从 Windows 访问

```text
\\wsl.localhost\Ubuntu-22.04\home\solomon
```

### Linux

任意本地磁盘目录，例如：

```text
/home/<user>/ai-maas
```

## 1.7 Windows 原生构建（占位）

```text
不推荐。
需要 Docker Desktop Linux containers。
Shell 脚本应使用 WSL2 Ubuntu，不要使用 PowerShell / Git Bash。
```

## 1.8 macOS 构建（占位）

```text
待补充：
- Intel Mac
- Apple Silicon
- Docker Desktop 资源限制
- 文件共享性能
```

## 1.9 Podman（占位）

```text
待补充：
- podman compose
- rootless 网络
- 与 Docker Desktop 的差异
```

## 相关

- [02 网络与镜像源](./02-network-registry.md)
- [03 磁盘与资源](./03-disk-resources.md)
- [04 配置与启动](./04-config-startup.md)

## 1.10 WSL 验证脚本

最小构建：

```bash
bash deploy/scripts/verify-build-minimal.sh
```

核心栈：

```bash
bash deploy/scripts/verify-core-stack.sh
```

8 GB WSL：

```bash
OPENMAAS_ALLOW_LOW_MEMORY=1 bash deploy/scripts/verify-core-stack.sh
```

停止核心栈：

```bash
bash deploy/scripts/verify-core-stack.sh --down
```

分批验证基模、数据集、镜像：

```bash
bash deploy/scripts/verify-pull-batches.sh model
bash deploy/scripts/verify-pull-batches.sh dataset
bash deploy/scripts/verify-pull-batches.sh image
```

P0 功能批次：

```bash
# 首次改密后用 MAAS_PASS 覆盖初始密码
MAAS_PASS='当前管理员密码' bash deploy/scripts/verify-feature-batches.sh inference
MAAS_PASS='当前管理员密码' bash deploy/scripts/verify-feature-batches.sh eval
bash deploy/scripts/verify-feature-batches.sh file
bash deploy/scripts/verify-feature-batches.sh restart-prepare
# 手动 wsl --shutdown 后
bash deploy/scripts/verify-feature-batches.sh restart-verify
```

对象存储（Silo）固定 tag 预检（标准镜像，不要使用 distroless）：

```bash
docker pull pgsty/silo:RELEASE.2026-12-16T00-00-00Z
```

如果镜像站拒绝，需要代理、换源或离线导入。
