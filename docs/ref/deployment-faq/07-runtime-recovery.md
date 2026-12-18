[简体中文](./07-runtime-recovery.md) | [English](./07-runtime-recovery.en.md)

# 07 运行与恢复

> 覆盖：启动顺序、健康检查、网关、OOM、数据库恢复、迁移、节点离线。
> 返回：[FAQ 索引](./README.md)

## 7.1 启动后前端打不开

**排查顺序**

```bash
cd deploy/docker-compose
docker compose --env-file .env.quickstart \
  -f docker-compose.yml -f docker-compose.quickstart.yml ps
```

网关：

```bash
docker compose --env-file .env.quickstart \
  -f docker-compose.yml -f docker-compose.quickstart.yml \
  logs -f maas-gateway
```

前端：

```bash
docker compose --env-file .env.quickstart \
  -f docker-compose.yml -f docker-compose.quickstart.yml \
  logs -f maas-web
```

常见原因：

- 容器仍在启动。
- 端口 `18080` / `5173` 被占用。
- 数据库初始化未完成。
- 内存不足导致容器退出。
- Docker Hub 拉取失败。

## 7.2 网关 500 / 网络异常

**现象**

```text
Connection refused: /172.24.0.x:8082
```

或前端提示：

```text
网络异常，请检查连接
```

**根因**

容器重建后 IP 变化，网关仍路由到旧实例。

**处置**

```bash
docker compose --env-file .env.quickstart \
  -f docker-compose.yml -f docker-compose.quickstart.yml \
  up -d --no-deps --force-recreate maas-gateway
```

等待网关健康后重试。

## 7.3 容器 OOM 后不自动重启

```bash
docker inspect -f '{{.Name}} oom={{.State.OOMKilled}} policy={{.HostConfig.RestartPolicy.Name}}' \
  maas-image-service
```

恢复：

```bash
docker compose --env-file .env.quickstart \
  -f docker-compose.yml -f docker-compose.quickstart.yml \
  up -d --no-deps image-service
```

长期处置：

- 增加内存。
- 检查 JVM 堆配置。
- 检查容器 `mem_limit`。
- 避免并发重负载任务。

## 7.4 `relation "xxx" does not exist`

**根因**

- 连接到了错误的数据库。
- 初始化 SQL 未执行。
- 数据目录被替换为空卷。
- 错误叠加了 E2E overlay。

**检查**

```bash
docker exec -it maas-postgres psql -U maas -d maas -c '\dn'
```

**恢复**

如果是 E2E overlay 导致：

```bash
cd deploy/docker-compose
docker compose -f docker-compose.yml up -d --no-deps --force-recreate postgres
docker inspect maas-postgres --format '{{range .Mounts}}{{println .Type .Source .Destination}}{{end}}'
```

严禁日常环境使用：

```bash
docker compose -f docker-compose.yml -f docker-compose.e2e.yml up -d
```

详细见 [troubleshooting.md](../troubleshooting.md)。

## 7.5 数据库迁移失败

**现象**

- 服务启动失败。
- 日志出现 Flyway migration 错误。
- 版本不一致。

**检查**

```bash
docker logs maas-model-service
docker logs maas-postgres
```

**处置**

- 确认镜像版本与数据库版本匹配。
- 不要直接修改已执行迁移。
- 恢复数据目录前先备份。
- 升级前阅读发布说明。

## 7.6 重置本地数据

**警告**

会删除本地 PostgreSQL、MinIO、Nacos、Redis 数据。

```bash
cd deploy/docker-compose
docker compose --env-file .env.quickstart \
  -f docker-compose.yml -f docker-compose.quickstart.yml down
```

确认后删除：

```text
deploy/docker-compose/docker_data/
```

不要删除正在使用的生产数据目录。

## 7.7 节点离线

**现象**

```text
server rejected WebSocket connection: HTTP 429
```

或：

```text
node-agent offline
```

**处置**

- 检查 node-agent 日志。
- 检查网关限流。
- 检查 bootstrap token。
- 检查控制面地址。
- 清理旧限流键。

详见 [troubleshooting.md](../troubleshooting.md)。

## 7.8 服务启动顺序

建议等待：

```text
PostgreSQL → Nacos / Redis / MinIO → 业务服务 → Gateway → Web
```

Quickstart 已配置健康检查和 `depends_on`，但仍需给首次初始化留时间。

## 7.9 GPU 调度（占位）

```text
待补充：
- NVIDIA
- AMD ROCm
- 昇腾
- GPU 租约
- 显存 OOM
```


## 7.10 serving-service 健康状态 DOWN / 网关 503

**现象**

```text
GET /api/v1/inference-capabilities -> 503
serving-service logs: Mail health check failed
```

**根因**

`serving-service` 配置了邮件告警发送能力。
如果 `SPRING_MAIL_*` 未配置完整，Spring Boot Actuator 的 mail health indicator 会返回 DOWN，导致 `/actuator/health` 非 200，Compose 健康检查失败，网关无法选择该实例。

**处置**

Compose 已默认关闭邮件健康检查：

```yaml
MANAGEMENT_HEALTH_MAIL_ENABLED: "false"
```

重建：

```bash
cd deploy/docker-compose
docker compose --env-file .env.quickstart \
  -f docker-compose.yml -f docker-compose.quickstart.yml \
  up -d --no-deps --force-recreate serving-service

docker compose --env-file .env.quickstart \
  -f docker-compose.yml -f docker-compose.quickstart.yml \
  up -d --no-deps --force-recreate maas-gateway
```

验证：

```bash
docker inspect -f '{{.State.Health.Status}}' maas-serving-service
curl -s http://localhost:18080/actuator/health
```

## 相关

- [05 依赖组件](./05-dependencies.md)
- [08 安全与访问](./08-security-access.md)
- [10 附录](./10-appendix.md)
