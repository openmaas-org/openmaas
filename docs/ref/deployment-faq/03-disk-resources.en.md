[English](./03-disk-resources.en.md) | [简体中文](./03-disk-resources.md)

# 03 Disk and Resources

> Covers: C drive, Docker data drive, WSL VHDX, build cache, memory OOM.
> Back to: [FAQ Index](./README.en.md)

## 3.1 Insufficient C Drive Space

**Symptom**

- Docker build fails midway.
- Docker Desktop becomes unresponsive.
- Available space on the C drive drops rapidly.
- WSL reports `no space left on device`.

**Recommended Space**

```text
Full stack: 60–80 GB
Minimal build verification: 40 GB
```

**Resolution**

### Windows + WSL2

1. Clean up temporary files and old installers.
2. Migrate the Docker Desktop data drive.
3. Migrate the WSL distro if necessary.

Docker Desktop:

```text
Settings → Resources → Advanced → Disk image location
```

Set it to a drive with more space, for example:

```text
E:\DockerData
```

Click `Apply & restart`.

### Linux

Check:

```bash
df -h
docker system df
du -sh /var/lib/docker
```

Clean up:

```bash
docker builder prune
docker image prune
```

Do not run `docker system prune -a --volumes` in production.

### macOS

Placeholder: Docker Desktop → Settings → Resources → Advanced.

## 3.2 Docker Desktop Disk Image Location Is Set But the Directory Is Empty

**Symptom**

```text
Disk image location: D:\DockerData\DockerDesktopWSL
D:\DockerData is empty
```

**Possible Causes**

1. `Apply & restart` was not clicked.
2. Docker Desktop's WSL2 data is still managed by the `docker-desktop` distro.
3. No images have been pulled or containers started yet.

**Troubleshooting**

```powershell
wsl --list --verbose

Get-ChildItem HKCU:\Software\Microsoft\Windows\CurrentVersion\Lxss |
  ForEach-Object { Get-ItemProperty $_.PSPath } |
  Select-Object DistributionName, Version, BasePath

Get-ChildItem D:\DockerData -Force -Recurse |
  Select-Object FullName, Length
```

Focus on the `BasePath` of `docker-desktop`.

Do not move VHDX files manually. Prefer migrating through the Docker Desktop UI.

## 3.3 Where Does `/home/user` Actually Live

WSL2's `/home/...` lives in the `ext4.vhdx` virtual disk, not in a regular Windows directory.

```bash
df -h /home/solomon
findmnt -T /home/solomon
```

Access from Windows:

```text
\\wsl.localhost\Ubuntu-22.04\home\solomon
```

Find the VHDX:

```powershell
Get-ChildItem C:\Users\solom\AppData\Local -Filter ext4.vhdx -Recurse -ErrorAction SilentlyContinue |
  Select-Object FullName, @{n='GB';e={[math]::Round($_.Length/1GB,2)}}
```

## 3.4 Build Cache Takes Up Too Much Space

```bash
docker system df
```

Clean up build cache:

```bash
docker builder prune
```

Clean up unused images:

```bash
docker image prune
```

Note:

```text
builder prune deletes build cache, so the next build will be slower.
```

## 3.5 Container OOM / Out of Memory

**Symptom**

- Containers exit repeatedly.
- `OOMKilled=true`.
- Java logs show `OutOfMemoryError`.
- A 16 GB machine becomes sluggish after starting the full stack.

**Check**

```bash
docker inspect -f '{{.Name}} oom={{.State.OOMKilled}} policy={{.HostConfig.RestartPolicy.Name}}' $(docker ps -aq)
docker stats --no-stream
```

**Windows + WSL2**

`C:\Users\<user>\.wslconfig`:

```ini
[wsl2]
memory=8GB
processors=4
swap=8GB
localhostForwarding=true
```

```powershell
wsl --shutdown
```

A 16 GB machine is not recommended for running the full 30-container platform.

**Linux**

```bash
free -h
cat /proc/meminfo
systemd-cgls
```

**macOS**

Placeholder: adjust CPU / Memory in Docker Desktop → Resources.

## 3.6 Resource Planning Recommendations

| Scenario | Memory | Disk |
|---|---|---|
| Minimal build verification | 16 GB | 40 GB |
| CPU single-host experience | 32 GB | 60 GB |
| Full GPU platform | 64 GB+ | 200 GB+ |

## 3.7 swap (Placeholder)

```text
To be added:
- WSL2 swap
- Linux swapfile
- Container memory swap limit
```

## 3.8 GPU Memory (Placeholder)

```text
To be added:
- NVIDIA
- AMD ROCm
- Ascend
- Windows Docker Desktop limitations
```

## Related

- [04 Configuration and Startup](./04-config-startup.en.md)
- [07 Runtime and Recovery](./07-runtime-recovery.en.md)
- [10 Appendix](./10-appendix.en.md)
