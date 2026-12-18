[简体中文](./deployment-timezone.md) | [English](./deployment-timezone.en.md)

# 部署时区指南（海外部署）

> 适用：使用 Docker Compose / Quickstart / Helm 部署 OpenMaas（含独立算力节点）。
> 相关：@docs/ref/deploy-env.md、@docs/ref/deployment-faq/04-config-startup.md、@deploy/helm/maas/README.md、@docs/ref/deployment-timezone.md

## 1. 先区分两类“时区”

| 类型 | 由谁决定 | 影响 |
|---|---|---|
| **部署时区** | `.env` 的 `TZ`（Helm: `global.timezone`） | 容器/JVM/Python 进程时区、日志；**配额日/月重置、计量与用量日聚合、成本中心预算月、统计桶、Cron 定时任务、日期筛选的日界** |
| **浏览器显示时区** | 用户浏览器（前端 `formatDate` 使用 `Intl`，未指定 timeZone） | 页面上的 `createdAt/updatedAt/日志/通知` 等绝对时间戳按浏览器本地时区显示 |

- 默认部署时区为 `Asia/Shanghai`（保持与中文/国内既有部署兼容）。
- 海外部署应在**首次启动前**把部署时区设为目标 IANA 时区。

## 2. 如何选择

- **单市场部署**：选当地 IANA 时区（如 `Europe/London`、`America/Los_Angeles`），配额重置、Cron、日报/月报按当地自然日。
- **多地区/全球/云上运维**：推荐 `UTC`。
- 使用 IANA 名称（`Asia/Shanghai`、`UTC`、`America/New_York`），不要用 `CST` 这类缩写。
- 当前**不支持按用户/租户设置业务时区**；一个部署只有一套业务时区。页面绝对时间仍按浏览器本地显示。

## 3. Docker Compose（一键栈 / 管理面+运行面分离部署）

在首次 `docker compose up -d` 前：

1. 复制并编辑 `.env`（`deploy/docker-compose/.env.example` 为模板）：
   ```env
   # 唯一事实源；未设置 TZ 时回退 MAAS_TZ，再回退 Asia/Shanghai
   TZ=UTC
   MAAS_TZ=UTC   # 可选，建议与 TZ 同值
   ```
2. 分离部署时，管理节点 `deploy/docker-compose/.env` 与算力节点 `deploy/docker-compose/runtime/.env` 都设置 `TZ`（保持一致）。
3. 启动：
   ```bash
   cd deploy/docker-compose
   docker compose --env-file .env up -d
   ```
4. 说明：
   - Compose 中 `TZ`/`MAAS_TZ`/`PGTZ` 均从 `${TZ:-${MAAS_TZ:-Asia/Shanghai}}` 派生，因此只设置 `MAAS_TZ` 也能生效，但 **`TZ` 优先**，建议两者一致。
   - Java 服务：`TZ` 决定 JVM 默认/业务日界，`MAAS_TZ` 决定 Jackson 时区；Postgres：`TZ` + `PGTZ`。
   - 运行时 worker 与服务均注入 `TZ`；node-agent 额外注入 `MAAS_TZ` 给被编排组件。

## 4. Quickstart（单机体验）

`quickstart.env.example` 已提供 `TZ=Asia/Shanghai`。海外部署：首次运行 `bash deploy/scripts/quickstart.sh` 前编辑 `.env.quickstart` 或模板：

```env
TZ=UTC
```

（`quickstart.sh` 使用 `--env-file deploy/docker-compose/.env.quickstart`，重启后仍生效。）

## 5. Helm / Kubernetes

在 `values.yaml` 或 `--set` 中设置：

```yaml
global:
  timezone: "UTC"   # 或 Europe/London / America/Los_Angeles
```

渲染结果：
- 通用 ConfigMap 注入 `TZ` 与 `MAAS_TZ`（控制面 Java 服务、运行时 Pod 通过 `envFrom` 继承）；
- 内置 PostgreSQL 注入 `TZ` 与 `PGTZ`；内置 Redis/MinIO/Nacos 注入 `TZ`。
- 更换后执行 `helm upgrade` 滚动更新；运行时节点上的组件容器需在管理面卸载重部署以应用新 `TZ`/`MAAS_TZ`。

## 6. 独立计算节点（node-agent）

- 管理面生成的接入命令会**自动携带管理面时区**：
  - Linux：`curl -fsSL "<url>" | TZ=<zone> MAAS_TZ=<zone> bash`
  - Windows：`powershell ... "$env:TZ='<zone>';$env:MAAS_TZ='<zone>'; irm '<url>' | iex"`
- 时区取自 node-service 进程的 `MAAS_TZ`/`TZ`（Compose/Helm 已注入）。
- 若手工运行 `install-node-agent.sh`，请显式传入：
  ```bash
  TZ=UTC MAAS_TZ=UTC bash install-node-agent.sh ...
  # 或
  curl -fsSL "<join-url>" | TZ=UTC MAAS_TZ=UTC bash
  ```
- node-agent 会把时区注入其编排的组件容器（组件 deploy `env.TZ` 可覆盖）。

## 7. 验证

```bash
# 容器进程时区
docker exec maas-admin-service date '+%Y-%m-%d %H:%M:%S %Z%z'
docker exec maas-postgres psql -U maas -d maas -c 'show timezone;'
# 运行时/节点
docker exec maas-node-agent date '+%Y-%m-%d %H:%M:%S %Z%z'
# 统一验证脚本（TZ env + 容器内 date 汇总）
bash deploy/scripts/apply-timezone.sh --verify-only --tz UTC
```

- API 时间戳带偏移；前端按浏览器本地时区显示。
- 若镜像缺少 tzdata（`/usr/share/zoneinfo`），`TZ` 会静默失效；基础/运行时镜像已默认安装 tzdata，旧/极简镜像需重建。

## 8. 修改已有部署的时区

```bash
# 1) 写回 .env/.env.quickstart 的 TZ/MAAS_TZ，并以新时区重建当前运行中的 maas 服务
bash deploy/scripts/apply-timezone.sh --tz UTC --yes
# 2) 独立算力节点：重跑接入命令（自动带新时区），或手工传 TZ/MAAS_TZ 重装
# 3) 管理面：对由 node-agent 编排的组件执行「卸载→重新部署」以注入新 TZ/MAAS_TZ
```

**注意**：已有环境切换时区会改变配额日/月、用量计量、成本中心月、统计分区的日界；历史 `DATE` 数据（`usage_daily`、GPU 指标分区等）仍按旧时区生成，需评估/迁移。新部署请务必在首次启动前设好时区。

## 9. 当前边界

- 业务时区为部署级；没有租户/用户时区偏好、没有前端时区选择器。
- Cron 触发器与 `@Scheduled` 任务按部署时区执行；触发器 UI 暂未提供时区字段/提示。
- 前端部分默认日期/文件名的生成仍使用 UTC（`toISOString().slice`），月末/日界附近可能与部署时区相差一天；后续统一改造。
- 推荐海外新部署：`TZ=UTC`（多地区）或当地 IANA 时区（单市场）。
