[简体中文](./04-config-startup.md) | [English](./04-config-startup.en.md)

# 04 配置与启动

> 覆盖：`.env`、Compose、端口、密码、profile、权限。
> 返回：[FAQ 索引](./README.md)

## 4.1 `.env`、`.env.quickstart`、`quickstart.env.example` 的关系

```text
quickstart.env.example   模板，含占位符
.env.quickstart          本地实际配置，含随机密钥，不能提交
.env                     完整部署/内部环境配置
```

Quickstart 自动生成：

```bash
bash deploy/scripts/quickstart.sh --dry-run
```

不要直接把 `quickstart.env.example` 当作 `.env.quickstart` 使用。

## 4.2 Compose 报缺少必填变量

**现象**

```text
required variable MAAS_AGENT_IMAGE is missing a value
```

**处置**

```bash
bash deploy/scripts/quickstart.sh --dry-run
docker compose --env-file .env.quickstart \
  -f docker-compose.yml -f docker-compose.quickstart.yml config
```

使用完整内部配置时，确保 `.env` 包含必填镜像变量。

## 4.2.1 海外部署如何设置时区

默认部署时区为 `Asia/Shanghai`；海外新部署应在首次启动前设置 `TZ`（IANA 名称，如 `UTC`、`America/Los_Angeles`、`Europe/London`）：

- Compose：编辑 `deploy/docker-compose/.env`（分离部署还需 `runtime/.env`）的 `TZ`，再 `docker compose --env-file .env up -d`。
- Quickstart：在 `.env.quickstart` 中设置 `TZ=UTC`（模板已含 `TZ=Asia/Shanghai`）。
- Helm：`values.yaml` 的 `global.timezone`（渲染到 ConfigMap `TZ`/`MAAS_TZ` 与 Postgres `PGTZ`）。
- 独立算力节点：使用管理面生成的接入命令（自动携带时区）；手工安装时显式传 `TZ=... MAAS_TZ=...`。

注意：部署时区影响配额日/月重置、计量与用量日聚合、成本中心月、统计、Cron 与日志；前端绝对时间仍按浏览器本地时区显示。详见 `docs/ref/deployment-timezone.md`。

## 4.3 端口冲突

默认端口：

```text
Web:       5173
Gateway:   18080
MinIO:     19000 / 19001
Postgres:  15432
Redis:     16379
Nacos:     18848 / 19849
```

### Linux / WSL2

```bash
ss -lntp | grep -E '5173|18080|19000|15432'
```

### Windows PowerShell

```powershell
netstat -ano | findstr :18080
Get-Process -Id <PID>
```

### 处置

修改 `.env.quickstart` 中的宿主机端口映射后重启。

## 4.3.1 非 localhost 访问

Quickstart 会自动检测宿主机 IP 并写入 `.env.quickstart`：

- 本机浏览器 / SSH 隧道 / IDE 端口转发：`http://localhost:5173`
- 局域网或云主机桌面浏览器：`http://<宿主机IP>:5173`
- Gateway API/健康检查：`http://<宿主机IP>:18080/actuator/health`（不是 Web 登录页）

> 文件预览/下载会直连 MinIO 预签名地址（默认 `19000`）；远程访问需同时放行/转发 `19000`，MinIO 控制台为 `19001`。

### 防火墙与访问方式

- 仅本机使用：`MAAS_HOST_IP=127.0.0.1 bash deploy/scripts/quickstart.sh`
- 指定 IP：`bash deploy/scripts/quickstart.sh --host-ip 192.0.2.20`
- Windows + WSL2 优先打开 `http://localhost:5173`；若自动检测到的 WSL2 IP 在 Windows 浏览器不可达，使用 `MAAS_HOST_IP=127.0.0.1 bash deploy/scripts/quickstart.sh`。
- 局域网访问需在防火墙/云安全组放行 TCP `5173`（Web）与 `19000`（文件预览）；`18080/19001` 仅在需要 API/控制台时放行。
- 远程环境推荐使用 SSH 端口转发（不暴露公网）：

```bash
ssh -N -L 5173:127.0.0.1:5173 \
  -L 19000:127.0.0.1:19000 \
  -L 18080:127.0.0.1:18080 \
  -L 19001:127.0.0.1:19001 <user>@<host>
```

VS Code Remote / 云端 IDE 可在 Ports 面板转发同样端口。

### 自动配置的字段

Quickstart 会按检测到的 IP 更新：

```text
MAAS_HOST_IP
MAAS_PUBLIC_HOST
MAAS_WEB_BASE_URL
VITE_ALLOWED_HOSTS
MINIO_PUBLIC_ENDPOINT / MINIO_SERVER_URL / MINIO_BROWSER_REDIRECT_URL
MINIO_API_CORS_ALLOW_ORIGIN
```

手工 Compose 时若访问 `http://<宿主机IP>:5173` 出现 403 `Blocked request`，检查 `VITE_ALLOWED_HOSTS` 是否包含该 IP/域名；若文件预览/上传失败，检查 MinIO 地址与 CORS 配置。

**安全提醒**：`18080/19000/19001` 属于管理与数据面，不要直接暴露公网；公网访问请使用反向代理 + TLS，并修改初始管理员密码。详见 [FAQ 08 安全与访问](./08-security-access.md)。

## 4.4 管理员密码在哪里

```bash
grep '^ADMIN_INITIAL_PASSWORD=' deploy/docker-compose/.env.quickstart
```

或：

```bash
bash deploy/scripts/quickstart.sh --dry-run
```

`.env.quickstart` 含密钥，不要提交。

## 4.5 登录失败 / 密码已修改

占位：

```text
待补充：
- 首次登录强制改密
- 管理员重置密码
- 多租户登录
```

## 4.6 可选 profile 怎么启用

查看：

```bash
bash deploy/scripts/apps.sh list
```

启用示例：

```bash
bash deploy/scripts/apps.sh enable speech
bash deploy/scripts/apps.sh enable chat
```

等价：

```bash
docker compose --profile speech up -d
```

Quickstart 默认不启动可选 App Plane。

## 4.7 `image-scanner` 默认不启动

Quickstart overlay 中：

```yaml
image-scanner:
  profiles: ["scanner"]
```

需要时：

```bash
docker compose --env-file .env.quickstart \
  -f docker-compose.yml -f docker-compose.quickstart.yml \
  --profile scanner up -d
```

## 4.8 文件权限（Linux）

**现象**

```text
permission denied while trying to connect to the Docker daemon socket
```

**处置**

```bash
sudo usermod -aG docker "$USER"
newgrp docker
```

## 4.9 SELinux / AppArmor（占位）

```text
待补充：
- SELinux enforcing
- bind mount 拒绝访问
- AppArmor profile
```

## 4.10 rootless Docker（占位）

```text
待补充：
- rootless 端口限制
- cgroup v2
- 与 Docker Desktop 的差异
```

## 4.11 脚本执行权限

```bash
chmod +x deploy/scripts/*.sh
```

如果仓库中权限位丢失：

```bash
git update-index --chmod=+x deploy/scripts/quickstart.sh
```

## 4.12 修改密码提示“用户不存在”

**现象**

```text
修改密码失败：用户不存在
```

**根因**

旧版 `admin-service` 的自助改密接口把网关传入的数字用户 ID 当成用户名查询：

```text
X-User-Id: 2104...
X-Username: admin
```

服务端执行的是按用户名查询 `2104...`，因此找不到用户。

如果网关启用了静态账号，`X-User-Id` 可能等于 `admin`，所以部分环境表面正常，Quickstart 登录 admin-service 时会失败。

**修复**

升级并重建 `admin-service`。修复后使用 `X-Username` 查询用户。

```bash
cd ~/ai-maas
docker compose --env-file deploy/docker-compose/.env.quickstart \
  -f deploy/docker-compose/docker-compose.yml \
  -f deploy/docker-compose/docker-compose.quickstart.yml \
  build admin-service

docker compose --env-file deploy/docker-compose/.env.quickstart \
  -f deploy/docker-compose/docker-compose.yml \
  -f deploy/docker-compose/docker-compose.quickstart.yml \
  up -d --no-deps --force-recreate admin-service
```

**验证**

重新登录后修改密码应成功。
如果仍失败，检查网关请求头：

```bash
docker logs maas-gateway --tail=100
```

确认 `X-Username` 为实际登录名，而不是数字 ID。


## 4.13 多租户登录

单租户部署无需填写租户。
多租户部署可在登录页展开“租户登录（可选）”：

```text
tenantCode   = acme
tenantDomain = acme.example.com
```

请求示例：

```json
{
  "username": "admin",
  "password": "******",
  "tenantCode": "acme"
}
```

优先级：

```text
tenantCode > tenantDomain > 默认租户
```

后端会校验租户是否存在且状态为 `active`；禁用租户下的用户不能登录。
平台管理员默认仍属于租户 `0`。

租户域名在“管理 → 租户”中配置。

## 相关

- [01 环境与安装](./01-environment.md)
- [03 磁盘与资源](./03-disk-resources.md)
- [07 运行与恢复](./07-runtime-recovery.md)
