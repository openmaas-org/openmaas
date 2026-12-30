[English](./01-environment.en.md) | [简体中文](./01-environment.md)

# 01 Environment and Installation

> Covers: Windows, WSL, Docker Desktop, Linux, Shell scripts, and paths.
> Have not installed Git / Docker / Compose yet? Start with [00 Environment Prerequisites](./00-prerequisites.en.md).
> Back to: [FAQ Index](./README.en.md)

## 1.1 `docker could not be found` in WSL

**Symptom**

```text
The command 'docker' could not be found in this WSL 2 distro.
We recommend to activate the WSL integration in Docker Desktop settings.
```

**Root Cause**

Ubuntu is not connected to Docker Desktop's WSL Integration, or the integration was disabled after Docker Desktop restarted.

### Windows + WSL2

```text
Docker Desktop
→ Settings
→ Resources
→ WSL Integration
```

Enable:

```text
✅ Enable integration with my default WSL distro
✅ Ubuntu-22.04
```

Click `Apply & restart`, then close and reopen the Ubuntu terminal.

Verify:

```bash
which docker
docker context ls
docker info
```

Expected:

```text
/usr/bin/docker
desktop-linux *
```

Do not install `docker.io` inside Ubuntu, otherwise it will conflict with the Docker Desktop engine.

### Linux + Docker Engine

After installing Docker Engine, add the user to the docker group:

```bash
sudo usermod -aG docker "$USER"
newgrp docker
docker version
```

### macOS

Placeholder: first check whether Docker Desktop is running and whether `docker` is in PATH.

## 1.2 WSL Default Distro Is CentOS / WSL1

**Symptom**

```text
wsl --list --verbose
centos  Stopped  1
```

Docker Desktop requires WSL2.

### Recommended: Install Ubuntu 22.04

```powershell
wsl --set-default-version 2
wsl --install -d Ubuntu-22.04
wsl --set-default Ubuntu-22.04
wsl --list --verbose
```

Expected:

```text
Ubuntu-22.04  Running  2
docker-desktop Running 2
```

CentOS can be kept, but do not use it for builds.

### Remove the Old Distro

After confirming there is no data in it:

```powershell
wsl --unregister centos
```

This command deletes all data in that distro.

## 1.3 Relationship Between WSL2 and docker-desktop

```text
Ubuntu-22.04       Daily development, git, bash, docker CLI
docker-desktop     Docker Engine, images, containers, volumes, build cache
```

- Keep code and commands in Ubuntu.
- Do not enter `docker-desktop` for development.
- Do not manually modify `docker-desktop` files.
- After Docker Desktop exits, the `docker` command is unavailable.

Check:

```powershell
wsl --list --verbose
```

```bash
docker context ls
```

## 1.4 Shell Script Reports `bad interpreter` / `^M`

**Symptom**

```text
bash: ./quickstart.sh: /usr/bin/env bash^M: bad interpreter
```

**Root Cause**

Windows CRLF line endings were brought into the Shell script.

### Windows + WSL2

Reset and check out in WSL:

```bash
git config --global core.autocrlf input
cd ~/ai-maas
git checkout -- deploy/scripts
```

Or convert:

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

Placeholder: use `dos2unix` or `perl -pi -e 's/\r$//'`.

## 1.5 Script Does Not Exist or Code Is Not Up to Date

**Symptom**

```text
bash: deploy/scripts/verify-build-minimal.sh: No such file or directory
```

**Resolution**

```bash
cd ~/ai-maas
git pull --ff-only
git log -1 --oneline
ls -l deploy/scripts/
```

Confirm that the current branch and commit are correct.

## 1.6 Where Should the Source Code Be Placed

### Windows + WSL2

Recommended:

```text
/home/<user>/ai-maas
```

Not recommended:

```text
/mnt/c/Users/<user>/ai-maas
```

The WSL2 filesystem is significantly faster for Docker build, npm, and Maven.

### Accessing from Windows

```text
\\wsl.localhost\Ubuntu-22.04\home\solomon
```

### Linux

Any local disk directory, for example:

```text
/home/<user>/ai-maas
```

## 1.7 Windows Native Build (Placeholder)

```text
Not recommended.
Docker Desktop Linux containers are required.
Shell scripts should use WSL2 Ubuntu, not PowerShell / Git Bash.
```

## 1.8 macOS Build (Placeholder)

```text
To be added:
- Intel Mac
- Apple Silicon
- Docker Desktop resource limits
- File sharing performance
```

## 1.9 Podman (Placeholder)

```text
To be added:
- podman compose
- rootless networking
- Differences from Docker Desktop
```

## Related

- [02 Network and Registries](./02-network-registry.en.md)
- [03 Disk and Resources](./03-disk-resources.en.md)
- [04 Configuration and Startup](./04-config-startup.en.md)

## 1.10 WSL Verification Scripts

Minimal build:

```bash
bash deploy/scripts/verify-build-minimal.sh
```

Core stack:

```bash
bash deploy/scripts/verify-core-stack.sh
```

8 GB WSL:

```bash
OPENMAAS_ALLOW_LOW_MEMORY=1 bash deploy/scripts/verify-core-stack.sh
```

Stop the core stack:

```bash
bash deploy/scripts/verify-core-stack.sh --down
```

Verify Base Models, datasets, and images in batches:

```bash
bash deploy/scripts/verify-pull-batches.sh model
bash deploy/scripts/verify-pull-batches.sh dataset
bash deploy/scripts/verify-pull-batches.sh image
```

P0 feature batches:

```bash
# Override the initial password with MAAS_PASS after changing it for the first time
MAAS_PASS='current admin password' bash deploy/scripts/verify-feature-batches.sh inference
MAAS_PASS='current admin password' bash deploy/scripts/verify-feature-batches.sh eval
bash deploy/scripts/verify-feature-batches.sh file
bash deploy/scripts/verify-feature-batches.sh restart-prepare
# After manually running wsl --shutdown
bash deploy/scripts/verify-feature-batches.sh restart-verify
```

Object storage (Silo) pinned tag pre-check (standard image; do not use distroless):

```bash
docker pull pgsty/silo:RELEASE.2026-12-16T00-00-00Z
```

If the registry mirror rejects it, use a proxy, switch to another mirror, or import it offline.
