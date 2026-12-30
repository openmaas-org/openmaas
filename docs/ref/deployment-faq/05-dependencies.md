[简体中文](./05-dependencies.md) | [English](./05-dependencies.en.md)

# 05 依赖组件

> 覆盖：PostgreSQL、Silo（MinIO 兼容对象存储）、Nacos、Redis、Gateway、image-scanner、ClamAV。
> 返回：[FAQ 索引](./README.md)

## 5.1 PostgreSQL 初始化失败

**现象**

- 服务启动后报 `relation "xxx" does not exist`。
- 日志显示连接成功，但业务表缺失。
- 前端菜单数据加载失败。

**检查**

```bash
cd deploy/docker-compose
docker compose --env-file .env.quickstart ps postgres
docker logs maas-postgres
docker exec -it maas-postgres psql -U maas -d maas -c '\dn'
```

**常见原因**

- 使用了错误的 Compose overlay。
- 数据目录被替换为空卷。
- 初始化 SQL 未执行完。
- 连接到了另一个 PostgreSQL 实例。

**严格禁止**

不要把 E2E overlay 叠加到日常环境：

```bash
# 禁止
docker compose -f docker-compose.yml -f docker-compose.e2e.yml up -d
```

E2E 必须使用独立 project name：

```bash
docker compose -p maas-e2e -f docker-compose.yml -f docker-compose.e2e.yml up -d
```

详细记录见 [troubleshooting.md](../troubleshooting.md)。

### Linux / WSL2 检查

```bash
docker inspect maas-postgres --format '{{range .Mounts}}{{println .Type .Source .Destination}}{{end}}'
```

### macOS / 外部 PostgreSQL

占位。

## 5.2 对象存储（Silo，MinIO 兼容）预签名失败 / 文件预览失败 / CORS

**现象**

- 上传成功但预览失败。
- 浏览器控制台报 CORS。
- 预签名 URL 指向 `minio:9000`（Silo 兼容服务名）或内网地址。

**根因**

`MINIO_PUBLIC_ENDPOINT` 必须是浏览器可达地址，不能使用容器名。

**本机 Quickstart**

```env
MINIO_PUBLIC_ENDPOINT=http://127.0.0.1:19000
MINIO_SERVER_URL=http://127.0.0.1:19000
MINIO_BROWSER_REDIRECT_URL=http://127.0.0.1:19001
MINIO_API_CORS_ALLOW_ORIGIN=http://localhost:5173,http://127.0.0.1:5173
```

修改后重启：

```bash
docker compose --env-file .env.quickstart \
  -f docker-compose.yml -f docker-compose.quickstart.yml \
  up -d --force-recreate minio
```

**局域网 / VPN**

改成浏览器可访问的宿主机 IP 或域名，例如：

```env
MINIO_PUBLIC_ENDPOINT=http://minio.example.com:19000
```

同时把 Web 来源加入 CORS。

### 对象存储（Silo）镜像被镜像站拒绝

`Quickstart` 固定使用：

```text
pgsty/silo:RELEASE.2026-12-16T00-00-00Z
```

如果出现：

```text
error from registry: denied
```

固定 tag 不能绕过 registry 拒绝，需要：

- 配置 Docker Desktop 代理；
- 换一个支持 `pgsty/silo` 的镜像源；
- 在可访问环境 `docker save` 后离线 `docker load`；
- 使用外部 S3 兼容存储。

验证：

```bash
docker pull pgsty/silo:RELEASE.2026-12-16T00-00-00Z
```

### Kubernetes / 外部 S3

占位：

```text
- 外部 S3 兼容存储
- 预签名 Host
- Ingress / TLS
```

## 5.3 Nacos 启动慢 / 服务注册失败

**检查**

```bash
docker logs maas-nacos
curl -f http://localhost:18848/nacos
```

**常见原因**

- 内存不足。
- 端口冲突。
- 数据库未就绪。
- 服务启动顺序过早。

## 5.4 Redis 连接失败

```bash
docker exec maas-redis redis-cli ping
```

预期：

```text
PONG
```

检查：

- `REDIS_HOST` / `REDIS_PORT`。
- 容器是否在同一网络。
- 密码配置是否一致。

## 5.5 Gateway 500 / 网络异常

先看网关日志：

```bash
docker compose --env-file .env.quickstart \
  -f docker-compose.yml -f docker-compose.quickstart.yml \
  logs -f maas-gateway
```

如果日志中出现旧容器 IP：

```text
Connection refused: /172.24.0.x:8082
```

重建网关：

```bash
docker compose --env-file .env.quickstart \
  -f docker-compose.yml -f docker-compose.quickstart.yml \
  up -d --no-deps --force-recreate maas-gateway
```

更多见 [07 运行与恢复](./07-runtime-recovery.md)。

## 5.6 image-scanner 启动失败

Quickstart 默认不启动 `image-scanner`。

启用的前提：

```text
- 已构建 maas/image-scanner:0.2.0
- Trivy 数据库可访问
- 磁盘空间足够
```

占位：

```text
- 离线 Trivy DB
- 私有 registry 扫描
- SBOM / 证书
```

## 5.7 ClamAV 启动慢（可选能力）

ClamAV 默认关闭；首次启用时 `security-clamd` 加载病毒库可能较慢。手动构建并启用：`bash deploy/scripts/build-clamav.sh` + `bash deploy/scripts/clamav.sh enable`，或一键 `bash deploy/scripts/clamav.sh enable --build`；Quickstart 全新部署使用 `bash deploy/scripts/quickstart.sh --with-clamav`。

检查：

```bash
docker logs maas-security-clamd
bash deploy/scripts/clamav.sh status
```

占位：

```text
- 离线病毒库
- 大文件扫描
- 内存限制
```

## 5.8 外部数据库 / 外部对象存储（占位）

```text
待补充：
- 外部 PostgreSQL
- 外部 S3 / OSS / COS
- TLS
- 网络 ACL
- 凭据轮换
```

## 相关

- [03 磁盘与资源](./03-disk-resources.md)
- [06 构建与镜像](./06-build-images.md)
- [07 运行与恢复](./07-runtime-recovery.md)
- [troubleshooting.md](../troubleshooting.md)
