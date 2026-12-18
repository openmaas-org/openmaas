[简体中文](./03-disk-resources.md) | [English](./03-disk-resources.en.md)

# 03 磁盘与资源

> 覆盖：C 盘、Docker 数据盘、WSL VHDX、构建缓存、内存 OOM。
> 返回：[FAQ 索引](./README.md)

## 3.1 C 盘空间不足

**现象**

- Docker 构建中途失败。
- Docker Desktop 无响应。
- C 盘可用空间快速下降。
- WSL 报 `no space left on device`。

**建议空间**

```text
完整栈：60–80 GB
最小构建验证：40 GB
```

**处置**

### Windows + WSL2

1. 清理临时文件和旧安装包。
2. 迁移 Docker Desktop 数据盘。
3. 必要时迁移 WSL 发行版。

Docker Desktop：

```text
Settings → Resources → Advanced → Disk image location
```

设置到空间较大的盘，例如：

```text
E:\DockerData
```

点击 `Apply & restart`。

### Linux

检查：

```bash
df -h
docker system df
du -sh /var/lib/docker
```

清理：

```bash
docker builder prune
docker image prune
```

不要在生产环境执行 `docker system prune -a --volumes`。

### macOS

占位：Docker Desktop → Settings → Resources → Advanced。

## 3.2 Docker Desktop 设置了 Disk image location 但目录为空

**现象**

```text
Disk image location: D:\DockerData\DockerDesktopWSL
D:\DockerData 为空
```

**可能原因**

1. 没有点击 `Apply & restart`。
2. Docker Desktop 的 WSL2 数据仍由 `docker-desktop` 分发管理。
3. 还没有拉取镜像或启动容器。

**排查**

```powershell
wsl --list --verbose

Get-ChildItem HKCU:\Software\Microsoft\Windows\CurrentVersion\Lxss |
  ForEach-Object { Get-ItemProperty $_.PSPath } |
  Select-Object DistributionName, Version, BasePath

Get-ChildItem D:\DockerData -Force -Recurse |
  Select-Object FullName, Length
```

重点看 `docker-desktop` 的 `BasePath`。

不要手工移动 VHDX。优先通过 Docker Desktop UI 迁移。

## 3.3 `/home/user` 实际存在哪里

WSL2 的 `/home/...` 位于 `ext4.vhdx` 虚拟磁盘，不是 Windows 普通目录。

```bash
df -h /home/solomon
findmnt -T /home/solomon
```

从 Windows 访问：

```text
\\wsl.localhost\Ubuntu-22.04\home\solomon
```

查找 VHDX：

```powershell
Get-ChildItem C:\Users\solom\AppData\Local -Filter ext4.vhdx -Recurse -ErrorAction SilentlyContinue |
  Select-Object FullName, @{n='GB';e={[math]::Round($_.Length/1GB,2)}}
```

## 3.4 构建缓存占用过大

```bash
docker system df
```

清理构建缓存：

```bash
docker builder prune
```

清理未使用镜像：

```bash
docker image prune
```

注意：

```text
builder prune 会删除构建缓存，下一次构建会变慢。
```

## 3.5 容器 OOM / 内存不足

**现象**

- 容器反复退出。
- `OOMKilled=true`。
- Java 日志出现 `OutOfMemoryError`。
- 16 GB 机器启动完整栈后系统卡顿。

**检查**

```bash
docker inspect -f '{{.Name}} oom={{.State.OOMKilled}} policy={{.HostConfig.RestartPolicy.Name}}' $(docker ps -aq)
docker stats --no-stream
```

**Windows + WSL2**

`C:\Users\<user>\.wslconfig`：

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

16 GB 机器不建议运行完整 30 容器平台。

**Linux**

```bash
free -h
cat /proc/meminfo
systemd-cgls
```

**macOS**

占位：Docker Desktop → Resources 调整 CPU / Memory。

## 3.6 资源规划建议

| 场景 | 内存 | 磁盘 |
|---|---|---|
| 最小构建验证 | 16 GB | 40 GB |
| CPU 单机体验 | 32 GB | 60 GB |
| 完整 GPU 平台 | 64 GB+ | 200 GB+ |

## 3.7 swap（占位）

```text
待补充：
- WSL2 swap
- Linux swapfile
- 容器 memory swap limit
```

## 3.8 GPU 显存（占位）

```text
待补充：
- NVIDIA
- AMD ROCm
- 昇腾
- Windows Docker Desktop 限制
```

## 相关

- [04 配置与启动](./04-config-startup.md)
- [07 运行与恢复](./07-runtime-recovery.md)
- [10 附录](./10-appendix.md)
