[简体中文](./00-prerequisites.md) | [English](./00-prerequisites.en.md)

# 00 环境预准备

> 覆盖：Git、Docker Engine / Docker Desktop、Docker Compose v2、权限、磁盘/内存、端口与网络预检。
> 目标：从干净机器安装并验证基础环境，然后进入 [Quickstart](../../../QUICKSTART.zh-CN.md)。
> 已安装环境的故障排查见 [01 环境与安装](./01-environment.md)。

## 0.1 支持范围与资源基线

| 环境 | 支持状态 | 建议 |
|---|---|---|
| Ubuntu 22.04 / 24.04（Linux x86_64） | 推荐，完整验证 | 首选部署与体验环境 |
| Windows 10/11 + WSL2 + Docker Desktop | 支持 | 仓库放在 WSL2 的 `~/ai-maas`，不要放 `/mnt/c` |
| macOS + Docker Desktop | 基础步骤，未完整验证 | 仅建议体验；Apple Silicon 可能需模拟构建，优先使用 Linux/WSL2 |

资源基线：

- CPU：建议 4 核及以上。
- 内存：建议 16 GB 及以上；低内存 WSL2 仅适合最小构建验证。
- 磁盘：建议 20 GB 以上可用空间（构建缓存会产生额外占用）。
- 网络：首次构建需要访问代码托管（Gitee/GitHub）、Docker Hub 或镜像源、Maven / npm / PyPI / HuggingFace（默认镜像）等依赖源。
- 端口：默认使用 `5173`（Web）、`18080`（Gateway API）、`19000/19001`（对象存储 Silo，MinIO 兼容）、`15432/16379/18848/19849`（中间件），需保持空闲。

## 0.2 安装 Git

### Ubuntu 22.04 / 24.04（含 WSL2）

```bash
sudo apt update
sudo apt install -y git
git --version
```

Windows + WSL2 建议在 WSL2 中设置换行符，避免脚本出现 `^M`：

```bash
git config --global core.autocrlf input
```

### macOS

```bash
xcode-select --install   # 或已安装 Homebrew 时使用 brew install git
git --version
```

## 0.3 安装 Docker Engine 与 Docker Compose v2

> OpenMaas 需要 Docker 24+ 与 Docker Compose v2（命令为 `docker compose`，不是旧版 `docker-compose`）。

### Ubuntu 22.04 / 24.04

使用 Docker 官方 apt 仓库安装 Docker Engine 与 Compose 插件：

```bash
sudo apt update
sudo apt install -y ca-certificates curl gnupg
sudo install -m 0755 -d /etc/apt/keyrings
curl -fsSL https://download.docker.com/linux/ubuntu/gpg | sudo gpg --dearmor -o /etc/apt/keyrings/docker.gpg
sudo chmod a+r /etc/apt/keyrings/docker.gpg
echo "deb [arch=$(dpkg --print-architecture) signed-by=/etc/apt/keyrings/docker.gpg] https://download.docker.com/linux/ubuntu $(. /etc/os-release && echo "$VERSION_CODENAME") stable" | sudo tee /etc/apt/sources.list.d/docker.list > /dev/null
sudo apt update
sudo apt install -y docker-ce docker-ce-cli containerd.io docker-buildx-plugin docker-compose-plugin
sudo systemctl enable --now docker
sudo usermod -aG docker "$USER"
newgrp docker
```

验证：

```bash
docker version
docker compose version
docker info
```

- 执行 `usermod` 后需要重新打开终端（或执行 `newgrp docker`）才能免 `sudo` 使用 Docker。
- 若当前网络无法访问 `download.docker.com`，请使用可访问的镜像源或离线安装包；不要使用来源不明的安装脚本。

### Windows 11 + WSL2 + Docker Desktop

管理员 PowerShell 中安装并确认 WSL2：

```powershell
wsl --set-default-version 2
wsl --install -d Ubuntu-22.04
wsl --set-default Ubuntu-22.04
wsl --list --verbose
```

然后：

1. 安装并启动 Docker Desktop；
2. 打开 `Docker Desktop → Settings → Resources → WSL Integration`，启用 `Ubuntu-22.04` 与默认发行版，点击 `Apply & restart`；
3. 重新打开 Ubuntu 终端，验证：

```bash
sudo apt update
sudo apt install -y git
git --version
docker version
docker compose version
docker info
```

- 不要在 WSL 内再安装 `docker.io`，避免与 Docker Desktop 引擎冲突。
- 仓库放在 WSL2 的 `~/ai-maas`，不要放在 `/mnt/c`。
- C 盘空间紧张时，在 Docker Desktop 设置中调整 Disk image location，详见 [FAQ 03 磁盘与资源](./03-disk-resources.md)。

### macOS（基础步骤）

1. 安装 Docker Desktop for Mac 并启动；
2. 在终端验证：

```bash
docker version
docker compose version
docker info
```

macOS 当前未完整验证；若遇到构建或网络差异，优先使用 Ubuntu 或 Windows WSL2。

## 0.4 基础配置与预检

推荐先运行一键环境预检（Quickstart 启动前也会自动调用）：

```bash
bash deploy/scripts/preflight-env.sh
```

- 检查 Git、Docker CLI、Compose v2、Docker daemon、CPU/内存/磁盘与默认端口占用；
- 失败时给出修复提示与文档链接，不自动安装软件、不修改系统配置；
- 严格模式（告警也视为失败，适合全新机器/CI）：`bash deploy/scripts/preflight-env.sh --strict`；
- 阈值覆盖：`MAAS_PREFLIGHT_MIN_DISK_GB`、`MAAS_PREFLIGHT_MIN_MEM_GB`、`MAAS_PREFLIGHT_MIN_CPU`；跳过端口检查：`MAAS_PREFLIGHT_SKIP_PORTS=1`；
- 已运行的 OpenMaas 栈占用默认端口时会给出告警，可忽略；临时跳过 Quickstart 预检使用 `--skip-preflight`（不推荐首次部署）。

也可以手工检查：

```bash
uname -a
git --version
docker version
docker compose version
docker info
df -h
free -h
ss -lntp | grep -E '5173|18080|19000|19001|15432'
```

- `ss` 无输出表示默认端口空闲；macOS 可用 `lsof -iTCP:5173 -sTCP:LISTEN`。
- Windows PowerShell 可补充 `wsl --list --verbose`、`wsl --status`。
- 时区默认 `Asia/Shanghai`；海外部署请查看 [部署时区指南](../deployment-timezone.md)。
- 中国网络拉取镜像失败时，使用 `--china-mirror` 或 `--mirror`，详见 [FAQ 02 网络与镜像源](./02-network-registry.md)。

网络预检（可选）：

```bash
docker pull hello-world && docker run --rm hello-world
```

## 0.5 获取代码并启动

```bash
git clone https://gitee.com/openmaas-org/openmaas.git
cd openmaas
bash deploy/scripts/quickstart.sh
```

Quickstart 默认会自动检测宿主机 IP，并在结束时输出本机与局域网/云主机访问地址：

- 本机或远程 SSH/IDE 端口转发：`http://localhost:5173`
- 局域网/云主机：`http://<宿主机IP>:5173`（需放行防火墙/安全组 5173；文件预览还需 19000）
- 仅本机访问：`MAAS_HOST_IP=127.0.0.1 bash deploy/scripts/quickstart.sh`
- 手动指定 IP：`bash deploy/scripts/quickstart.sh --host-ip 192.0.2.20`

`http://<宿主机IP>:18080` 是 Gateway API/健康检查入口，不是 Web 登录页。完整访问说明见 [Quickstart](../../../QUICKSTART.zh-CN.md)。

## 0.6 常见安装问题

| 现象 | 处置 |
|---|---|
| `git: command not found` | 按 0.2 安装 Git |
| `docker: command not found` | 安装 Docker Engine 或 Docker Desktop；WSL2 检查 WSL Integration |
| `permission denied while trying to connect to /var/run/docker.sock` | 执行 `sudo usermod -aG docker "$USER"` 后重新打开终端 |
| `Cannot connect to the Docker daemon` | Linux 启动 `docker` 服务；Windows/macOS 启动 Docker Desktop |
| `docker: 'compose' is not a docker command` | 安装 Compose v2 插件（`docker-compose-plugin`） |
| `no space left on device` / OOM | 清理磁盘或增加内存，见 [FAQ 03](./03-disk-resources.md) |
| `address already in use` | 释放端口或修改 `.env.quickstart` 映射，见 [FAQ 04](./04-config-startup.md) |
| 镜像拉取超时 | 配置代理/镜像源，见 [FAQ 02](./02-network-registry.md) |
| 非 localhost 访问被拦截（403） | 见 [FAQ 04 非 localhost 访问](./04-config-startup.md#431-非-localhost-访问) |

## 相关文档

- [Quickstart](../../../QUICKSTART.zh-CN.md)
- [01 环境与安装](./01-environment.md)
- [02 网络与镜像源](./02-network-registry.md)
- [04 配置与启动](./04-config-startup.md)
- [部署常见问题 FAQ](./README.md)
