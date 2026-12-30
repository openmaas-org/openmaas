[English](./00-prerequisites.en.md) | [简体中文](./00-prerequisites.md)

# 00 Environment Prerequisites

> Covers: Git, Docker Engine / Docker Desktop, Docker Compose v2, permissions, disk/memory, port and network preflight.
> Goal: install and verify the base environment on a clean machine, then proceed to [Quickstart](../../../QUICKSTART.md).
> For troubleshooting an already-installed environment, see [01 Environment and Installation](./01-environment.en.md).

## 0.1 Supported Platforms and Resource Baseline

| Environment | Support | Recommendation |
|---|---|---|
| Ubuntu 22.04 / 24.04 (Linux x86_64) | Recommended, fully validated | Preferred deployment and evaluation environment |
| Windows 10/11 + WSL2 + Docker Desktop | Supported | Keep the repository under `~/ai-maas` in WSL2, not `/mnt/c` |
| macOS + Docker Desktop | Basic steps, not fully validated | Experience only; Apple Silicon may require emulated builds; prefer Linux/WSL2 |

Resource baseline:

- CPU: 4 cores or more recommended.
- RAM: 16 GB or more recommended; low-memory WSL2 is only suitable for minimal build validation.
- Disk: 20 GB+ free space recommended (build caches require extra space).
- Network: first builds need access to code hosting (Gitee/GitHub), Docker Hub or registry mirrors, Maven / npm / PyPI / HuggingFace (default mirror), and other dependency sources.
- Ports: default `5173` (Web), `18080` (Gateway API), `19000/19001` (Silo object storage, MinIO-compatible), `15432/16379/18848/19849` (middleware) must be free.

## 0.2 Install Git

### Ubuntu 22.04 / 24.04 (including WSL2)

```bash
sudo apt update
sudo apt install -y git
git --version
```

For Windows + WSL2, configure line endings to avoid `^M` script errors:

```bash
git config --global core.autocrlf input
```

### macOS

```bash
xcode-select --install   # or: brew install git
git --version
```

## 0.3 Install Docker Engine and Docker Compose v2

> OpenMaas requires Docker 24+ and Docker Compose v2 (use `docker compose`, not legacy `docker-compose`).

### Ubuntu 22.04 / 24.04

Install Docker Engine and the Compose plugin from the official Docker apt repository:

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

Verify:

```bash
docker version
docker compose version
docker info
```

- After `usermod`, reopen the terminal (or run `newgrp docker`) before using Docker without `sudo`.
- If `download.docker.com` is unreachable, use an accessible registry mirror or an offline package; do not use unverified install scripts.

### Windows 11 + WSL2 + Docker Desktop

In an elevated PowerShell, install and verify WSL2:

```powershell
wsl --set-default-version 2
wsl --install -d Ubuntu-22.04
wsl --set-default Ubuntu-22.04
wsl --list --verbose
```

Then:

1. Install and start Docker Desktop;
2. Open `Docker Desktop → Settings → Resources → WSL Integration`, enable `Ubuntu-22.04` and the default distro, then click `Apply & restart`;
3. Reopen the Ubuntu terminal and verify:

```bash
sudo apt update
sudo apt install -y git
git --version
docker version
docker compose version
docker info
```

- Do not install `docker.io` inside WSL, as it conflicts with the Docker Desktop engine.
- Keep the repository under WSL2's `~/ai-maas`, not `/mnt/c`.
- If the C drive is low on space, change the Docker Desktop Disk image location; see [FAQ 03 Disk and Resources](./03-disk-resources.en.md).

### macOS (Basic Steps)

1. Install and start Docker Desktop for Mac;
2. Verify in a terminal:

```bash
docker version
docker compose version
docker info
```

macOS is not fully validated yet; if you hit build or network differences, prefer Ubuntu or Windows WSL2.

## 0.4 Basic Configuration and Preflight

Run the one-command environment preflight first (Quickstart also runs it automatically):

```bash
bash deploy/scripts/preflight-env.sh
```

- Checks Git, Docker CLI, Compose v2, Docker daemon, CPU/memory/disk, and default port usage;
- Prints actionable fixes with documentation links on failure; it does not install software or modify the system;
- Strict mode (warnings also fail; suitable for a fresh machine/CI): `bash deploy/scripts/preflight-env.sh --strict`;
- Threshold overrides: `MAAS_PREFLIGHT_MIN_DISK_GB`, `MAAS_PREFLIGHT_MIN_MEM_GB`, `MAAS_PREFLIGHT_MIN_CPU`; skip port checks with `MAAS_PREFLIGHT_SKIP_PORTS=1`;
- If a running OpenMaas stack occupies default ports, the warning can be ignored; to skip Quickstart preflight temporarily use `--skip-preflight` (not recommended for first deployment).

You can also check manually:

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

- Empty `ss` output means the default ports are free; on macOS use `lsof -iTCP:5173 -sTCP:LISTEN`.
- On Windows PowerShell you can also run `wsl --list --verbose` and `wsl --status`.
- The default timezone is `Asia/Shanghai`; for overseas deployments see the [Deployment Timezone Guide](../deployment-timezone.en.md).
- If image pulls fail on Chinese networks, use `--china-mirror` or `--mirror`; see [FAQ 02 Network and Registries](./02-network-registry.en.md).

Optional network check:

```bash
docker pull hello-world && docker run --rm hello-world
```

## 0.5 Clone and Start

```bash
git clone https://gitee.com/openmaas-org/openmaas.git
cd openmaas
bash deploy/scripts/quickstart.sh
```

By default, Quickstart detects the host IP and prints both local and LAN/cloud access addresses at the end:

- Local machine or remote SSH/IDE port forwarding: `http://localhost:5173`
- LAN/cloud host: `http://<host-ip>:5173` (allow ports 5173 and 19000 in the firewall/security group; 19000 is for file preview)
- Localhost only: `MAAS_HOST_IP=127.0.0.1 bash deploy/scripts/quickstart.sh`
- Explicit IP: `bash deploy/scripts/quickstart.sh --host-ip 192.0.2.20`

`http://<host-ip>:18080` is the Gateway API/health endpoint, not the Web login page. See [Quickstart](../../../QUICKSTART.md) for the full access guide.

## 0.6 Common Installation Issues

| Symptom | Resolution |
|---|---|
| `git: command not found` | Install Git as described in 0.2 |
| `docker: command not found` | Install Docker Engine or Docker Desktop; check WSL Integration for WSL2 |
| `permission denied while trying to connect to /var/run/docker.sock` | Run `sudo usermod -aG docker "$USER"`, then reopen the terminal |
| `Cannot connect to the Docker daemon` | Start the `docker` service on Linux; start Docker Desktop on Windows/macOS |
| `docker: 'compose' is not a docker command` | Install the Compose v2 plugin (`docker-compose-plugin`) |
| `no space left on device` / OOM | Free disk space or add RAM; see [FAQ 03](./03-disk-resources.en.md) |
| `address already in use` | Free the port or change mappings in `.env.quickstart`; see [FAQ 04](./04-config-startup.en.md) |
| Image pull timeouts | Configure proxy/mirror; see [FAQ 02](./02-network-registry.en.md) |
| Non-localhost access blocked (403) | See [FAQ 04 Non-localhost Access](./04-config-startup.en.md#431-non-localhost-access) |

## Related Documents

- [Quickstart](../../../QUICKSTART.md)
- [01 Environment and Installation](./01-environment.en.md)
- [02 Network and Registries](./02-network-registry.en.md)
- [04 Configuration and Startup](./04-config-startup.en.md)
- [Deployment FAQ](./README.en.md)
