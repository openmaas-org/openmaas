[简体中文](./troubleshooting.md) | [English](./troubleshooting.en.md)

# 故障排查（Troubleshooting）

> 共性问题汇总：现象 → 根因 → 处置 → 预防。新增问题请按此模板追加。
> 用户向部署问题优先看 [部署 FAQ](deployment-faq/README.md)。

## 0. 严格禁止：日常栈加载 `docker-compose.e2e.yml`

**现象**

- `maas-postgres` 重建后，服务日志大量 `relation "xxx" does not exist`。
- 前端多个菜单“数据加载失败”。
- 数据库仍有 schema，但业务表缺失或数据为空。

**根因**

`docker-compose.e2e.yml` 会把 PostgreSQL/MinIO/Nacos/Redis 从日常 bind 目录覆盖为 E2E 命名卷。日常项目叠加该 overlay 后，会挂载空的 E2E 数据卷。

**严格禁止**

```bash
# 严禁在日常/开发/演示环境执行
docker compose -f docker-compose.yml -f docker-compose.e2e.yml up -d
```

日常启动只使用：

```bash
cd deploy/docker-compose
docker compose up -d --build
```

E2E 必须使用独立 project name，并在专用测试环境运行：

```bash
docker compose -p maas-e2e -f docker-compose.yml -f docker-compose.e2e.yml up -d
```

**恢复**

```bash
cd deploy/docker-compose
docker compose -f docker-compose.yml up -d --no-deps --force-recreate postgres
docker inspect maas-postgres --format '{{range .Mounts}}{{println .Type .Source .Destination}}{{end}}'
```

完整记录见 `docs/records/incidents/2026-11-05-postgres-e2e-overlay.md`。


## 1.1 服务重建后网关 500 / 前端“网络异常”

**现象**

- 重建 dataset-service / model-service 等容器后，前端请求报“网络异常，请检查连接”，网关日志出现：
  ```text
  Connection refused: /172.24.0.x:8082
  ```
- 直接访问新容器正常，但经网关仍访问旧容器 IP。

**根因**

本地 Compose 重建容器后 IP 变化，Nacos 旧实例未及时从网关负载均衡列表中剔除，网关继续路由到已销毁的旧容器。

**处置**

```bash
cd deploy/docker-compose
docker compose up -d --no-deps --force-recreate maas-gateway
```

等待网关健康后重试。生产环境需确认注册中心注销旧实例和网关刷新策略。

**预防**

- 重建业务服务后如经网关 500，先检查网关日志中的目标 IP 是否为旧容器。
- 发布/重启窗口内避免同时重建多个被网关强依赖的服务。

## 1.2 容器 OOM 后没有自动重启

**现象**

- 服务日志出现 `Terminating due to java.lang.OutOfMemoryError: Java heap space`。
- 容器退出后一直保持 stopped，需要人工 `docker compose up`。

**根因**

- 容器没有配置 `restart`（Docker 默认 `no`）。
- JVM 配置了 `-XX:+ExitOnOutOfMemoryError`，OOM 时进程立即退出。

**处置**

```bash
docker inspect -f '{{.Name}} oom={{.State.OOMKilled}} policy={{.HostConfig.RestartPolicy.Name}}' maas-image-service
cd deploy/docker-compose
docker compose up -d --no-deps image-service
```

**修复**

- 管理面全部服务/基础设施统一 `restart: unless-stopped`。
- image-service 使用 60% 堆并开启 `HeapDumpOnOutOfMemoryError`。
- 堆转储目录：`deploy/docker-compose/docker_data/heapdumps/`。
- model-compressor 增加 sourceBytes 主机/cgroup 预检、低内存加载与 `MEMORY_INSUFFICIENT`；14B AWQ 不再等到加载 76% 才被 `-9` 杀死。
- 详见 `docs/plan/platform/container-runtime-resilience.md`。

**巡检**

```bash
bash deploy/scripts/check-container-oom.sh
bash deploy/scripts/check-container-oom.sh --fail-on-oom
```

Prometheus 告警：`MaasContainerOOMKilled`、`MaasContainerRestartStorm`。

## 2. 节点显示离线，agent 反复 “HTTP 429”（网关限流）

**现象**
- 计算节点长时间显示「离线」；`docker logs -f maas-node-agent` 持续输出：
  ```
  WARNING maas_runtime.connector connection lost: server rejected WebSocket connection: HTTP 429; reconnecting in 30.0s
  ```
- 重复执行一键接入仍无法上线；网关日志 `[GATEWAY RESPONSE] ... /ws/node-agent status=429`。

**根因**
- 网关限流（`GATEWAY_RATELIMIT_ENABLED=true`）采用 Redis 固定窗口计数，但旧实现仅在计数为 1 时设置 `EXPIRE`；一旦限流键**未设 TTL**，计数会**永久累积**，超过 `burst-capacity` 后对该 IP + 路径**持续 429**。
- 且 `/ws/**`（WebSocket 握手）被纳入限流，节点重连属正常行为，不应被 API 限流阻塞。
- 诊断命令：
  ```bash
  docker exec maas-redis redis-cli --scan --pattern 'maas:rl:*'
  # 典型异常：ttl=-1（永不过期）、count 很大
  docker exec maas-redis redis-cli ttl 'maas:rl:192.0.2.161:/ws/node-agent'
  ```

**处置（应急）**
```bash
deploy/scripts/clear-ratelimit.sh            # 清空 maas:rl:*
deploy/scripts/clear-ratelimit.sh --dry-run  # 仅查看待删键
```
清理后节点约 30s 内重连上线。

**修复（代码，已内置）**
- 限流键改为**时间窗口桶**（`maas:rl:{client}:{path}:{bucket}`）并保证 `EXPIRE`；窗口滚动即换新键，杜绝无 TTL 累积。
- 默认**排除** `/ws/`、`/actuator`、`/internal`（可用 `GATEWAY_RATELIMIT_EXCLUDE_PATHS` 覆盖）。
- 单测：`RateLimitGlobalFilterTest`（排除与窗口桶键）。

**预防**
- 网关升级后确认 `GATEWAY_RATELIMIT_EXCLUDE_PATHS` 含 `/ws/`。
- 监控 `maas:rl:*` 键数量与 TTL；对 `ttl=-1` 键告警。

**设计原则（长期，务必遵守）**
- **API 限流仅覆盖 REST 业务接口**（`/api/v1/**`）；**长连接（`/ws/**`）、健康检查（`/actuator/**`）、内部接口（`/internal/**`）不纳入限流**（默认排除，见 `GATEWAY_RATELIMIT_EXCLUDE_PATHS`）。
- 限流键**必须带 TTL**（采用时间窗口桶 `...:{bucket}`），禁止无过期计数。
- 参见 `docs/coding-guideline.md` 核心原则 #10。

## 2. 组件容器内 `localhost` 连接被拒 / 组件未注入环境

**现象**
- image-builder 日志：`[IMAGE INSPECTOR] start ... service=http://localhost:18092` 后持续 `poll failed: Connection refused`；前端拉取基础镜像失败。
- 其他运行时（model-puller/trainer/server/compressor/dataset-importer/inference-worker）连接控制面/MinIO 失败。

**根因**
- 组件在**节点上的容器**内运行，`localhost` 指向容器自身；而运行时默认值多为 `localhost:*`（如 `MAAS_IMAGE_URL=http://localhost:18092`、`MAAS_HUB_URL=ws://localhost:808x/...`、`MAAS_MINIO_ENDPOINT=localhost:9000`）。
- 控制面部署组件时**未注入**这些环境变量 → 落到默认 localhost。

**处置（代码，已内置）**
- 控制面 `ComponentEnvResolver` 在部署/重建组件时**按角色自动注入**（用户显式 env 优先）：
  - 通用：`MAAS_NODE_ID/TENANT_ID`、`MAAS_BOOTSTRAP_TOKEN`/`MAAS_INTERNAL_TOKEN`、`MAAS_MINIO_ENDPOINT(=<host>:19000)/ACCESS_KEY/SECRET_KEY/BUCKET`、`MAAS_HF_ENDPOINT`、`MAAS_MODELSCOPE_ENDPOINT`。
  - hub：`MAAS_HUB_URL=ws://<host>:18080/ws/{runtime|dataset|serving|compress}`。
  - image-builder：`MAAS_IMAGE_URL=http://<host>:18092`、`MAAS_REGISTRY_URL=<host>:15000`、`MAAS_BUILDER_NODE_ID`。
- 地址派生与管理面固定端口一致（网关 18080 / image-service 18092 / MinIO 19000）。
- 排查：组件详情「环境变量」应包含上述项；`exec printenv MAAS_IMAGE_URL` 应指向管理面主机而非 localhost。
- 另：部署对话框已**重置节点选择**（避免组件持续落在同一节点）。

**预防**
- 新增运行时若使用外部地址，必须通过 `ComponentEnvResolver` 注入，禁止依赖 localhost 默认值。

## 3. 拉取基础镜像失败：Docker manifest 415 / media-type 冲突 400

**现象**
- 前端拉取基础镜像失败，任务错误：
  - `415 Unsupported Media Type ... mediaType: application/vnd.docker.distribution.manifest.v2+json`
  - `400 ... changing manifest media-type from "application/vnd.oci.image.index.v1+json" to "application/vnd.oci.image.manifest.v1+json" is disallowed`
- 部分镜像（如 `postgres:16`）成功，Docker schema2 / manifest list 镜像失败。

**根因**
- 本地化直接透传上游 manifest 的 **Docker media type**；本地 registry（zot）不接受 Docker schema2/manifest list（415），或与**既有 tag 的 media type 冲突**（400，重拉已镜像）。
- 重建过滤索引时子项 mediaType 未统一为 OCI。

**处置（代码，已内置）**
- 本地化统一归一化为 **OCI**：叶子 manifest 重写 `mediaType` 为 OCI manifest 并**重算 digest**；多平台统一重建 **OCI index**（子项用归一化 digest/mediaType）。
- push tag 前**先删除既有 tag**（覆盖重拉/更新），解决 400 冲突。
- 影响范围：基础镜像拉取与（同一 `RegistryTransfer` 的）多架构推送。
- 实测：`curlimages/curl`、`busybox:1.36`（重拉）、`postgres:16` 全部成功。

**预防**
- 新增 registry 传输时保持“上游 media type → OCI 归一化 + tag 覆盖”不变；对多架构务必重建 OCI index。

## 4. 镜像命名迁移（旧 → 新）

**背景**：命名统一后，旧仓库路径需迁移（tag 不可变，故为**重新推送**）。

| 旧 | 新 |
|---|---|
| `maas/base/<name>:<tag>` | `public/base/<category>/<name>:<tag>` |
| `maas/base:<flavor>-latest` | `maas/flavor/<flavor>:latest` |
| `private/local/<name>:<tag>` | `private/<tenantId>/<name>:<tag>` |

**工具**：
- **服务端原地迁移（推荐）**：`POST /api/v1/images/base-images/{id}/relocate` 或 `POST /api/v1/images/base-images/relocate-all`（`{dryRun}`）——在本 registry 内把旧仓库复制到新路径，**保留 digest、不重下上游**；也可 `MAAS_TOKEN=... deploy/scripts/migrate-image-paths.sh --relocate-api [--dry-run]`。
- **续传会话持久化**：分块上传会话写入 `MAAS_IMAGE_UPLOAD_SESSION_DIR`（默认 `/app/uploads`，compose 挂载 `docker_data/image-upload`），容器重启后仍可续传；`UploadSessionCleaner` 按 `maas.image.upload.session-ttl-hours`(24) 每小时清理过期会话，目标 blob 已存在时亦清理残留。
- **清理旧路径**：`relocate` 支持 `?pruneOld=true`、`relocate-all {pruneOld:true}`、脚本 `--prune-old`（迁移成功后删除旧 tag）。
- **mount 优先**：`relocate`/层复制会先尝试同 registry 跨仓库 blob mount（零拷贝），失败回退 stream copy；迁移/重拉更快。
- **skopeo 迁移**：`deploy/scripts/migrate-image-paths.sh --registry <host:port> [--tenant 0] [--dry-run] [--yes]`（枚举 registry 目录并复制；默认仅打印计划）。
- 基础镜像仓库路径已由 `V10__base_image_repo_naming.sql` 归一化，`local_ref` 由 `V11__base_image_local_ref_align.sql` 对齐；随后用上面的工具把**实际镜像**复制到新路径，`relocate` 成功会刷新 `local_ref/local_available`。

**校验**：迁移后组件/引擎/规约引用新路径；`baseImage` 强校验仅接受 `public/base/<category>/...` 或 `public/engine/...`。

## 5. 暂停拉取后“继续/拉取”报“上游摘要未变化”

**现象**：基础镜像（如 `pytorch/pytorch:latest`）拉取中途暂停后，列表点“继续/拉取”提示“上游摘要未变化，如需强制更新请用重拉”；详情页点“拉取”却能入队。

**根因**：`pull-preview` 仅按 digest 比较返回 `same`，未看 `pullStatus`；前端列表 `onPull` 对 `same` 一律拦截（暂停态 digest 往往仍等于上游，故被误挡）。后端 `pull(force=false)` 实际仅在 `pullStatus=mirrored` 时跳过，暂停态本可恢复。另：`pause()` 会置 `cancelFlags`，而 `enqueue`/`retry` 未清除，导致“恢复”后立刻被 worker 判为“拉取已取消”落成 `cancelled`。

**修复**：
- `PullPreview` 增 `pullStatus`/`resumable`（暂停/取消/失败为 true）；前端 `onPull` 在 `resumable` 时忽略 `same` 直接恢复。
- `pull(force=false)` 对暂停态优先复用最近的 `paused` 任务（`retry`，保留已完成层与尝试次数），否则入队。
- `enqueue` 与 `retry` 均清除 `cancelFlags`/`pauseFlags`，避免恢复即取消。

**校验**：`ImagePullServiceTest`（paused+same→复用、mirrored+same→`-1`、preview.resumable、pause→resume→succeeded）；`npm run e2e:images` 断言“暂停后继续未被摘要门控”。

## 6. 拉取进度缺少速率与剩余时间

**需求**：进度条旁显示实时速率与 ETA。

**实现（前端采样）**：`useProgressRate` 组合式按轮询采样 `{done,ts}`，用 EWMA（默认 0.4）平滑瞬时速率，`eta=剩余字节/速率`；`formatRate`/`formatDuration`（`useLocale`）格式化。列表进度列、基础镜像详情页（补 1.5s 轮询）、拉取队列弹窗均展示 `12.3 MB/s · 剩余 1m20s`。状态切换（queued/paused/完成）重置采样，样本不足时不显示。

## 7. 大镜像拉取失败：`416 Requested range not satisfiable`

**现象**：大镜像（如 `ollama` 3.5GB）下载到 ~99% 后失败，报 `416 Requested range not satisfiable`（早期为 `Invalid HTTP method: PATCH`，已由 `JdkClientHttpRequestFactory` 修复）。

**根因**：blob 上传采用「下载到临时文件 → 分块 PATCH PUSH 到 zot」，续传会话（`location/offset`）持久化在 `MAAS_IMAGE_UPLOAD_SESSION_DIR`。当上次会话在 zot 侧已失效（过期/容器重启）或与当前仓库不匹配时，复用旧 `offset` 发送 `Content-Range`，zot 返回 416。

**最终根因**：分块 PATCH 的 `Content-Range` 写成了 HTTP 形式 `bytes <start>-<end>`；OCI Distribution 规范要求 `<start>-<end>`（**无 `bytes ` 前缀**），zot 因此返回 416。

**修复**：
- `Content-Range` 改为规范格式 `start-end`；分块 8MB→16MB。
- 续传会话键改为 `sha256(registry|repo|digest)`（`UploadSessionStore`），消除跨仓库/同 digest 冲突。
- PATCH 前 `GET` 上传 URL 校验服务端 offset（`Range` 头），不一致以服务端为准或从 0 重传；`416/404` 丢弃会话重传一次；成功后清理。
- 失败保留最后进度（不归零）。
- 实测 `ollama`(3.78GB) 端到端 `succeeded`；单测 `HttpRegistryTransferUploadTest`(含 416 重传)、`UploadSessionStoreTest`。

## 8. 大层反复失败：`copy blob failed: ...: closed`（ghcr 等大层）

**现象**：`llama.cpp:full-rocm` 的 7.37GB 层多次在 6~10 分钟后报 `closed`，每次重试都像从头下。

**根因**：blob 由 ghcr 307 重定向到 Azure（`pkg-containers.githubusercontent.com`），**支持 Range（实测 206）**，但这条长连接会被上游/网络中途关闭；原实现“每次任务尝试只重连一次”，断了就等 20s 再整层重来，迟迟完不成。

**修复**：`HttpRegistryTransfer.copyBlob` 改为**单任务内断点续传循环**——连接中断即从 `.part` 偏移立即 Range 重连（最多 60 次、递增退避），直至 SHA-256 校验通过再上传；`.part` 持久于 `MAAS_IMAGE_UPLOAD_SESSION_DIR`。日志新增 `[IMAGE MIRROR] download <digest> resumeFrom=<offset> status=206` 便于观测。

**建议**：超大层（数 GB）**避免并发拉取**（`MAAS_IMAGE_PULL_CONCURRENCY=1`），否则带宽竞争会更慢。

### 8.1 跨节点/跨容器断点续传（方案 A）
- 断点不再依赖本地 `/app/uploads`：新增 `image_blob_upload(registry,repository,digest,location,offset_bytes)`，**按目标 registry+仓库+digest** 持久化（任何节点/任务可读）。
- 拉取改为**流式**：`Range` 拉上游 → 分块 `PATCH` 推目标 registry；已传内容在 registry 的上传会话中（全局共享），任何节点可从 DB 偏移继续。
- 恢复：读 DB → `GET` 上传 URL 校验偏移（不支持则信任 DB 偏移）→ 从该偏移 Range 拉上游续传；`404/416` 才重建会话。
- 会话 TTL 24h（`BlobUploadSessionCleaner`）。实测：容器重建后任务自动重排并从 `resumeFrom=8423616 status=206` 继续。

## 9. GPU 进程终止联调（agent 私有 PID 命名空间）

**现象**：`os.kill(hostpid)` 在 node-agent 容器内无效（`PidMode` 非 host）。且 env 未上报卡进程 PID 时校验不通过。

**实现**：node-agent 用 docker.sock 识别**受管 GPU 容器**（devices/`DeviceRequests`），以容器内 `/proc` 读取 **容器内 PID** 上报（并入 `gpu_device.pids`）；终止时在**容器内** `sh -c "kill -TERM <pid>"`。发现并修复 `connector._on_gpu_kill_process` 误用 `self._handler`（漏括号）导致 "handler unsupported"。

**联调**：node-agent 升级至 0.4.9（基础镜像补 `video/render` 组）；创建带 `/dev/kfd,/dev/dri` 标签容器 → `gpu_device.pids` 上报 → `POST /gpu/kill-process` → 容器 `Exited(143)`、审计 `gpu_event(kill)`。

**注意**：需基础镜像含 `video`/`render` 组（`python:3.12-slim` 默认无 `render`，需派生镜像）。

- **node-agent 构建失败（flavor 基础/python 版本/组）**：默认基础用 `python:3.12-slim`（flavor 为 3.10，且缺 `render` 组）；Dockerfile 已补 `video/render` 组。若外部镜像站 403，改用本地/内置镜像。

- **邮件告警已验证**：163 SMTP(465/SSL) 配置后，GPU 阈值规则触发即发送成功（收件人确认收到）；未配置 SMTP 时自动跳过。企微渠道待联调。

## 9. 安全扫描从未成功（`No such file or directory: 'trivy'` / 一直 running）
- 现象：`image_inspect_task` 全部 `failed`，错误 `[Errno 2] ... 'trivy'`；或任务长期 `running`（trivy 卡在下载漏洞库）。
- 根因：image-builder 镜像未装 trivy/syft；builder 容器未注入 `MAAS_IMAGE_URL`/`MAAS_INTERNAL_TOKEN`（旧容器）；内网无外网导致 trivy DB 下载阻塞。
- 修复：
  1. 构建安全叠加镜像：`bash deploy/scripts/build-components.sh --role image-builder --security --registry <host>:15000 --tag <tag> --push`。
  2. 离线漏洞库：`docker tag aquasec/trivy-db:2 <host>:15000/maas/trivy-db:2 && docker push ...`，并在 builder 组件 env 设 `TRIVY_DB_REPOSITORY=<host>:15000/maas/trivy-db:2`、`TRIVY_INSECURE=true`。
  3. 重建组件使 env 生效（node-service 组件配置/`PUT /api/v1/components/{componentId}/config`）。
  4. 重置残留 `running` 任务为 `pending`：`update image.image_inspect_task set status='pending', node_id=null, started_at=null where status='running'`。
- 校验：builder 日志出现 `[IMAGE INSPECTOR] start ... tools=trivy` 与 `inspect task=... scanType=full`，`image_scan` 有新记录。

## 10. 扫描器（scanner）组件（表 scanner_task/scanner_result，接口 /internal/images/scans）
- **新增独立 `image-scanner` 角色**（`maas/image-scanner`）：仅做 SBOM/漏洞扫描（trivy/syft），**无 buildkit/docker.sock**；构建由 `image-builder` 独立承担。
- 环境由 node-service 自动注入：`MAAS_IMAGE_URL`、`MAAS_REGISTRY_URL`、`TRIVY_DB_REPOSITORY`、`TRIVY_JAVA_DB_REPOSITORY`、`TRIVY_INSECURE`、`MAAS_INTERNAL_TOKEN`。
- 若扫描器 `poll failed: 403`：确认 node-service 已注入 `MAAS_INTERNAL_TOKEN`（compose 需 `MAAS_NODE_INTERNAL_TOKEN: ${MAAS_INTERNAL_TOKEN}`），并重建组件使 env 生效。
- 若 `MANIFEST_UNKNOWN`：扫描引用应使用**本地摘要**（`localRef` 的 `@sha256`），由 image-service 侧解析（`ScanReference`）。
- 扫描 OOM（rc=137）：提高 scanner 内存（建议 ≥16GB）并降低 syft 并发（`MAAS_BUILDER_SYFT_PARALLELISM=1`）。
- 回退：重建带扫描工具的 image-builder（`--security`）即可恢复到“构建器兼扫描”。

## 数据集导入：Xet/CDN 失败与镜像限流（429）

- 现象：`CAS Client Error ... us.aws.cdn.hf.co/xorbs/...` 或 `/api/datasets/.../tree` 返回 429。
- 原因：`huggingface_hub` 默认启用 **Xet** 后端走 `cas-bridge`；镜像在大量请求下会 **429 限流**。
- 处理：dataset-importer 默认 **禁用 Xet**（`MAAS_HF_DISABLE_XET=true`）并使用**自研 httpx 快照抓取**（树列举 + `resolve` 直下、Range 续传）；镜像 429 时**自动回退直连 `huggingface.co`**。
- 排查：`docker logs -f maas-dataset-importer`；关注 `tree api HTTP 429` 与是否切到 `huggingface.co`。

### 数据集导入：重定向处理（307/302 → cas-bridge）

- 现象：`resolve` 返回 307/302 跳转到 `cas-bridge.xethub.hf.co`。
- 处理：dataset-importer **手动跟随重定向（≤5 跳）**：
  - **跨主机重定向移除 `Authorization`**（仅原始 HF 域携带 Token，避免令牌外泄/签名异常）；
  - `307/308` 保留方法与 `Range`；`302/303` 转为无 body 的 GET 并去掉 `Range`；
  - **跳数可配**：`MAAS_MAX_REDIRECTS`（默认 **16**）；**环检测**（重复 URL 即失败，避免死循环）；
  - 每跳记录 `[DATASET REDIRECT] <code> <fromHost/path> -> <toHost/path>`（去 query、截断，避免签名泄露与刷屏）。
- **并发下载**：`MAAS_DOWNLOAD_CONCURRENCY`（默认 **4**，部署默认 **8**），显著降低超多文件仓库耗时。
- **限流(429)防护**：下载命中 429 时读取 `Retry-After`（夹在 1–60s）退避重试，并在**多端点间轮换**（镜像 ↔ `huggingface.co`），退避叠加随机抖动避免惊群；并发过高（如 16）易触发镜像 429，建议 ≤8。
- **流水线（边下边传）**：导入改为「下载完成即上传 MinIO 并删除本地」，MinIO **处理中即持续写入**，不再“全部下完才上传”导致长时间为空、磁盘占满。
- **导入总超时**：`MAAS_IMPORT_TIMEOUT_S`（默认 **21600 秒 / 6h**，0 表示用服务端下发值），避免大仓库被较短时限截断。
- **日志降噪**：`dataset-importer` 启动将 `httpx`/`httpcore` 降到 WARNING；同主机 307（镜像 `resolve-cache`）重定向仅 DEBUG，跨主机重定向才 INFO。
- **大文件流式分片直传**：`size ≥ MAAS_LARGE_FILE_THRESHOLD_BYTES`（默认 **32MiB**）走「边下边分片传 MinIO」，**不落本地盘**；分片大小 `MAAS_PART_SIZE_BYTES`（默认 **16MiB**，MinIO 下限 5MiB）。小文件仍落盘后单次上传。
- **断点续传（跨主机）**：分片上传状态（`uploadId`/已完成分片）存于 MinIO 侧车对象 `<prefix>_resume/<rel>.json`，`ListParts` 对齐后续传；换节点/换任务仍可续传。
- **校验**：仅对**大文件**批量调用 `/paths-info` 取 LFS `sha256`（列表不用 `expand=true`，镜像上会变慢/卡住），完成后回读对象比对；无哈希则校验大小；不一致删除重传。
- **超时**：单文件读超时 `MAAS_HTTP_READ_TIMEOUT_S`（默认 600s，按单次 socket 读计，不限整文件时长）；任务总超时 `MAAS_IMPORT_TIMEOUT_S`（默认 **0=不限制**）。
- **HTTP 数据源**：`source=http`；`repoId` 为基础 URL 或 `.json` 清单；`files` 为显式 URL 列表或 glob。支持 HTML 目录索引递归 + glob、JSON 清单（url/size/sha256）、鉴权头（`MAAS_HTTP_AUTHORIZATION`/`MAAS_HTTP_TOKEN`）；**SSRF 防护默认禁内网/环回/链路本地/云元数据**，内网源需 `MAAS_HTTP_ALLOWED_HOSTS` 显式放行。复用流式分片/续传/校验/进度/暂停恢复。
- **文件预览格式化**：JSON/XML/CSV/Markdown/代码 等可在预览对话框用「格式化」开关优化显示（默认关、记忆偏好）；**解析失败回退原文**；**>2MB 禁用格式化**（避免阻塞）；格式化仅作用**已加载内容**，大文件需「继续加载」。
- **对话框显示其他实体数据（草稿串用）**：`PullDialog` 打开时按当前基模填充后又无条件 `draft.restore()`，sessionStorage 草稿覆盖为**上一次/其他模型**的来源/仓库 → 可能误拉。**修复**：绑定实体的对话框**禁用草稿**、打开时**先清空再按实体填充**、`watch` 同时监听 `visible` 与实体 id；规则见 `coding-guideline` 第六章。同类检查：训练任务的创建/编辑/克隆已统一走向导（`TrainingWizardView`，`?edit=`/`?clone=`），编辑态不 restore 草稿；纯新建（Register/Create*）保留草稿但先清空默认。
- **本地上传路径语义**：`v1/` 即数据集根；选择文件夹时**默认剥离顶层文件夹名**（仅保留内容与内部子目录），与 CLI 一致；可关闭剥离。列表/详情「追加文件」可补充上传到当前版本根，同名**覆盖**，`finalize` 读旧 `_manifest.json` **合并**并累加大小；亦可“新建版本后上传”。
- **浏览器直传（本机文件/目录）**：前端多文件/目录分片直传 MinIO。`POST /datasets/{id}/direct-uploads/init`（小文件返回预签名 PUT，大文件返回分片 `uploadId`）→ `presign` 取分片 URL → `complete` 合并 → `finalize` 写清单并置可用。分片 ETag 存 localStorage 支持**断点续传**。**前置**：`MINIO_PUBLIC_ENDPOINT` 对外可达 + MinIO CORS 暴露 `ETag`。
- **本地主机路径源**：`source=local`；`repoId` 为**容器内可见的绝对路径**（需将宿主目录 bind mount 进 `dataset-importer`），受 `MAAS_LOCAL_ALLOWED_ROOTS` 白名单限制（空=禁用），防路径越权。支持目录递归、glob、单文件；流式直传/续传/校验复用。
- **SFTP 源**：`source=sftp`；`repoId`=`sftp://user@host[:port]/path`；凭据 `MAAS_SFTP_USER/PASSWORD/KEY_PATH/KEY`，主机白名单 `MAAS_SFTP_ALLOWED_HOSTS`，主机公钥 `MAAS_SFTP_AUTO_ADD_HOST_KEY`（生产建议 false）。
- **文件预览（含导入中）**：`GET /datasets/{id}/files` 直接列 MinIO 已上传对象（过滤 `_manifest.json`/`*.part`/`_resume/`），无对象回退清单；`GET /datasets/{id}/files/tree?prefix=` 提供**层级目录懒加载**；`/files/content` 分片读取。前缀取 `dataset.storageUri` 优先，否则最近导入任务 `outputUri`（**触发时即写入**），故**导入过程中即可预览已完成文件**；详情页内嵌「文件预览」卡片并自动刷新。
- **暂停/恢复**：`POST /dataset-imports/{id}/pause|resume`；暂停=置 `paused` 并下发 `TASK_CANCEL`（**保留断点与 MinIO 分片侧车**），恢复=`paused→pending` 重新下发续传。运行时对同 taskId 重派视为「停旧启新」，避免「already running」；流式分片在传输中响应取消以尽快停止。导入 **文件通配符已持久化**（`files_json`），恢复/重派/自动重试不再丢失过滤条件。
- **失败自动重试**：单文件 `MAAS_FILE_MAX_RETRIES`（默认 8，保留分片续传）；任务级由 dataset-service 定时自动重发（默认无限，退避 30s；`maas.dataset.import.auto-retry-max-attempts=0`、`auto-retry-backoff-seconds=30`），任务被取消/放弃即停止（FAILED→PENDING→重派）。
- 与镜像 429 回退 `huggingface.co` 协同工作。
- **ModelScope 数据源**：列表 `GET /api/v1/datasets/{ns}/{name}/repo/tree?Revision=master&Recursive=true&PageNumber=&PageSize=`（`Data.Files`+`TotalCount` 分页，条目自带 `Sha256`）；下载 `GET /api/v1/datasets/{ns}/{name}/repo?Revision=&FilePath=`，普通文件直接 200，**LFS 302→`cdn-lfs-cn-1.modelscope.cn`（签名 URL，支持 Range）**，故 302 也保留 Range 以续传；默认分支 `master`（`main/HEAD` 自动归一）。启用 `MAAS_MODELSCOPE_TOKEN` 可访问私有数据集。

## 2. 界面整体响应变慢（DEBUG 日志过多）

**现象**
- 各页面 API 普遍变慢；`docker logs maas-gateway` 输出海量 `DEBUG`（含完整请求头/路由/指标观测）；`maas-model-service` 空闲也持续打印每条 SQL、Hikari、DispatcherServlet、WS PING/PONG。

**根因**
- 各服务 `application.yml` 曾设 `com.maas: DEBUG`，base-model 另有 `org.springframework.web/jdbc: DEBUG`、`com.zaxxer.hikari: DEBUG`；网关另有 `org.springframework.cloud.gateway: DEBUG`、`reactor.netty.http.client: DEBUG`。
- 无 `logback-spring.xml` → 默认**同步** ConsoleAppender 写 `json-file`，每条日志阻塞请求线程；数据增长（模型/变体/任务）使日志量随请求线性放大。

**处置**
- 统一降为 **INFO**（见各服务 `application.yml`）；新增 `logback-spring.xml` 以 `AsyncAppender` 异步输出（队列 1024、不丢弃、`includeCallerData=false`）。
- 网关 `[GATEWAY REQUEST]` 仅打印 X-* 头，且 `authorization/cookie/token/x-user-permissions` 值脱敏为 `***`。
- 修复 `dataset-service`/`serving-service`/`training-orchestration` 中错位的 `logging.events.channel`，恢复 `maas.events.channel`。

**预防**
- 默认 INFO；排障用环境变量临时开启后及时关闭：`LOGGING_LEVEL_COM_MAAS=DEBUG`、`LOGGING_LEVEL_ORG_SPRINGFRAMEWORK_JDBC=DEBUG`。
- 切勿在网关开启 `com.maas` 之外的框架 DEBUG（会 dump 完整头，含 token）。

## 3. 基模详情页/收尾扫描面板打开慢（空白约 10s 后报网络错误）

**现象**
- 打开基模详情页或「扫描分析」面板，约 10s 才出数据，或先提示网络连接错误。
- 后端接口实测很快（`/base-models/{id}`、`/variants`、`/model-asset-variants/{id}/scan-detail` 均 10–50ms）。

**根因**
- 前端 `BaseModelDetailView.load()` **串行 await `loadScan()`**：`loadScan` 会对**每个变体**调用 `scan-detail`（读 MinIO 报告 + 阶段 SQL），并 `Promise.all` 全部完成。任一请求慢/抖动（MinIO NFS 抖动、服务重启、扫描进行中），整页 `v-if="!loading"` 一直为假 → 页面空白直到 axios 15s 超时/报错。
- 运行时升级（Python 3.12）/服务重建会短暂中断后端与 SSE，恰好触发上述阻塞，表现为「今天升级后出现」。

**处置**
- 前端：`load()` 只等待 模型/拉取记录/变体，随后 `void loadScan()` **异步加载扫描面板**（面板自带 `scanLoading`）；扫描慢/失败不再阻塞整页。
- 后端：`GlobalExceptionHandler` 将 SSE/流式的客户端断开（Broken pipe/Connection reset/ClientAbort）降为 debug，不再打错误堆栈；`ModelAssetEventPort.append` 改 `ON CONFLICT DO NOTHING`，消除并发重复 eventId 报错。
- 运行排查：若 `scan-detail` 仍慢，查 MinIO/NFS（`df -h` on `maas-minio`、`iostat`）与是否有大模型扫描在跑。

**预防**
- 详情页重数据（扫描详情/报告）一律**独立加载**，不与首屏渲染串行。
- 后续可将 `/variants` 的 `sizeBytes` 与 `scan-detail` 批量接口化，消除按变体的 N+1 MinIO 读取。


## 扫描因内存保护跳过深度恶意扫描（depthLimited）

**现象**：基模扫描结论「待确认(warn)」，变体提示「运行时 model-scanner-1；容器内存配额 …；深度扫描阈值 …；已跳过该文件深度恶意扫描」。

**阈值规则**：**深度扫描阈值 = 容器内存配额 − 预留（默认预留 512 MiB）**（如 8GB→7.5GB，2GB→1.5GB）；超过该阈值的文件（或外部扫描子进程超时/超限）跳过深度恶意扫描（保留内置 opcode + clamd），并记 `depthLimited`。`malware_max_bytes` 现已由该预算自动派生（不再单独配置）。

**内存语义**：`SCANNER_MEM_LIMIT` 是容器 **cgroup 上限（cap），非预留**——按实际使用占用、释放即归还。

**调整方法（env + 重建）**：
1. `deploy/docker-compose/.env`：`SCANNER_MEM_LIMIT=8g`（提高配额即提高阈值）；可选 `MALWARE_MEMORY_RESERVE_MB=512`（预留）。
2. 重建：`cd deploy/docker-compose && docker compose up -d --no-build model-scanner`
3. 重新扫描：详情页「重新分析」或 `POST /api/v1/base-models/{id}/asset-scan`

> 阈值随配额伸缩：配额越高可深度扫描越大文件；异常文件仍由子进程 rlimit 安全降级。

## 基础镜像拉取报“平台不匹配: linux/arm64 not in [linux/amd64, linux/arm64/v8]”

**现象**：拉取仅单平台（config 报 `linux/arm64`，无 variant）的镜像（如 NVIDIA Jetson `l4t-pytorch`）时失败；镜像本身可用。

**根因**：平台过滤对 **variant** 严格比较——请求列表含 `linux/arm64/v8`，而单 manifest 的 config 只报 `linux/arm64`（variant 省略），被判为不匹配。按 OCI/Docker 约定，arm64 省略 variant 等价于 `v8`。

**修复（`ImageMirrorService.matches`）**：变体兼容比较——请求未指定变体视为通配；空变体按架构默认归一（`arm64→v8`、`arm→v7`）。因此 `linux/arm64` ⇄ `linux/arm64/v8` 视为同一平台。

**处理**：升级 image-service 后重试拉取任务（`POST /api/v1/images/base-images/pull-tasks/{id}/retry`）。

## 大文件拉取收尾报 NoSuchUpload（multipart uploadId 失效）

**现象**：超大文件（如 100GB+ safetensors）下载完成后，上传收尾报
`S3 operation failed; code: NoSuchUpload ... The specified multipart upload does not exist`，任务反复重试仍失败。

**根因**：`MinioStorage.upload_resumable` 使用了**已失效的 multipart uploadId**（MinIO 对“未完成分片上传”的生命周期中止/过期，或旧上传被 abort）。原实现 `_list_parts` 的异常被吞掉后继续用坏 uploadId `_upload_part` → 抛 NoSuchUpload；状态文件反复复用坏 ID → 任务级重试风暴。

**修复**（`runtimes/common/maas_runtime/storage.py`）：
- uploadId 失效时先**收养**该对象仍存在的其它未完成上传（复用其分片），否则重新 initiate；
- 运行中分片上传 `NoSuchUpload` → 中止旧上传、重建并仅补缺失分片（一次性重试）；
- 本地已下载的 `.part` **保留**（仅上传成功后才删），不会重新下载。

**运维**：MinIO 桶（`maas-models`）若配置“中止未完成分片上传”的生命周期属正常策略，客户端自愈即可；如需更长保留可调整桶生命周期。

## 基模扫描报“引用分片缺失”，但文件实际存在

**现象**：`model.safetensors.index.json` 完整性校验失败，如“引用分片 2 个，缺失 2 个 [model-00001-of-00002.safetensors, ...]”，但对象在 MinIO 中确实存在、可预览；常见于含多个组件目录（如 `scheduler`/`training_args`）的仓库。

**根因**：`model.safetensors.index.json` 是**根级共享文件**，被每个变体（含组件变体）用于校验；而分片只归属**权重变体**。原实现仅用「本变体自有文件 + 根级共享文件」判定存在性，组件变体看不到别变体的分片 → 误报缺失。

**修复**（`runtimes/model-scanner/src/model_scanner/verify.py`）：分片路径按**索引所在目录**拼接后**查询存储实存**（HEAD）判定，不再仅凭变体文件集合；仅当存储中确实不存在才判缺失。

**处理**：升级 model-scanner（≥0.2.5）后「重新分析」。

## 训练作业在首步/rollout 期间莫名失败：node-agent docker 读超时（Read timed out）

**现象**：作业进入 `running` 后短时间失败，`errorMessage` 类似
`INTERNAL_ERROR: UnixHTTPConnectionPool(host='localhost', port=None): Read timed out. (read timeout=60)`；
容器日志停在首个前向/rollout 之前（如仅 `[GRPO] start` / `[DIFF] start`）。

**根因**：不是控制面的“静默看门狗”，而是 **node-agent 的 docker SDK 客户端读超时**——`container.logs(stream=True, follow=True)` 在窗口内无新行即抛错。ROCm 首次 rollout / 内核即时编译（triton/MIOpen）会让主线程长时间无 stdout，超过历史默认 **60s** 被误判。语义区别见 `runtime-contract.md` 附录。

**处置**：
- 升级 node-agent（≥**0.4.25**）并 `POST /api/v1/nodes/{id}/update-agent`，其 `docker.from_env(timeout=MAAS_AGENT_DOCKER_TIMEOUT)` 默认 **3600s**；也可按需调大该 env。
- 升级 trainer（依赖公共模块 `maas_runtime/watchdog.py`）：主进程看门狗在静默期补 `log`（DEBUG）心跳，进入首步前主动报备编译静默；间隔 `MAAS_WATCHDOG_INTERVAL`（默认 18s）。该看门狗为**公共能力**，inference-worker / compressor 落地时同样复用。
**预防**：ROCm/GPU 新架构首发任务优先给足超时；长静默路径保留“报备一行 + watchdog 心跳”；勿把看门狗当健康检查（不自动 kill）。

## 构建完成后进度条仍停在较低百分比（如 40%）

**现象**：构建任务状态已 `succeeded`，但列表进度条停在 40%（或 90%）不显示 100%。

**根因**：builder 只在开始时上报 `build 40%`，终态（push/完成）**未上报 100%**（`push 90%` 仅 docker-cli 路径发出；buildctl 路径缺失）；控制面对 `result succeeded` 未归一化进度，且 `progress` 事件未做单调钳制。

**修复**：
- builder：起始 `prepare 10%`；构建中**按时间自动推进**（静默每 ~15s +2%，上限 85%）；buildctl 路径补 `push 90%`；`main` 在 `result` 前发 `push 100%`。
- 控制面：`progress` **单调钳制**（`max(old, incoming)`，只增不减）；`result succeeded` 强制 `progress=100`；失败/取消保留最后值（按状态色）。
- 前端：`succeeded` 固定显示 **100% + 绿色**（历史脏数据兜底）。

**验证**：实测进度 32→…→85→100，完成即 100%（绿）。

## 镜像 tag 解析挂起（zot on-demand sync 死锁）

**现象**：`GET /v2/<repo>/manifests/<tag>` 长时间无响应（curl 0 字节超时）；按 **digest** 读取正常；zot 日志出现：
`trying to get updated image by syncing on demand` + `image already demanded, waiting on channel`。

**根因**：zot `extensions.sync` 开启 `onDemand: true` 时，读取 tag 会尝试向上游（docker.io）同步；上游不可达（离线/网络受限）时请求一直等待 channel，表现为挂起。
影响面：构建创建/派发（`pinLocalBaseDigest` 解析 tag）、基础镜像 verify-local、builder 轮询等。

**处理**：
1. 本地已固定的底座不依赖上游：将 `onDemand` 关闭（`deploy/docker-compose/registry/zot-config.json` → `sync.registries[].onDemand=false`，可配 `pollInterval: "6h"` 做周期拉取），重启 `maas-registry`；
2. 规格模板使用 **digest 引用**（`repo@sha256:…`）或固定 `baseImageDigest`（守卫 `check-base-image-pin.sh`）；
3. 平台侧兜底：registry 客户端已加超时（connect 3s/read 5s）、`pinLocalBaseDigest` 对已固定 digest 跳过 tag 解析。

**验证**：`curl -m 5 -o /dev/null -w '%{http_code} %{time_total}\n' http://registry.example.com:15000/v2/public/base/training/rocm-pytorch/manifests/latest` → 200 且毫秒级；`POST /api/v1/images/base-images/{id}/verify-local` 返回 `localAvailable=true`。

## 宿主 CPU/内存打满（全量扫描 + 训练并发）

**现象**：`top` 显示 `99.9% sy`、load average >1000、swap 用尽；`maas-image-scanner` CPU 数百 %、内存数 GB。

**根因**：镜像全量扫描（trivy/syft/ONNX，3 万+ 组件、耗时 10+ 分钟）与训练任务并发；扫描容器此前**无 cgroup 限制**。

**处理**：
1. 等待/取消扫描任务，暂停训练任务（`POST /training-jobs/{id}/cancel`）；
2. 已为扫描器加限制：`MAAS_SCANNER_CPUS=2`、`MAAS_SCANNER_MEMORY=4g`、并发 1（见 `deploy-env.md`）；
3. 训练与全量扫描错峰；CPU 训练设置 `MAAS_TORCH_THREADS=4`（限制 torch 线程）。

## 10. vLLM EngineCore 空闲 100% CPU（ROCm/gfx1151）

**现象**
- 模型加载完成、无请求时，`VLLM::EngineCore` 持续约 100% 单核 CPU。
- `rocm-smi` GPU use = 0%，VRAM 正常占用。
- 停止端点后 CPU 立即回落。

**根因**
- `strace` 可见 `AMDKFD_IOC_WAIT_EVENTS` 高速循环；`gdb` native 栈落在 `libhsa-runtime64.so.1`。
- 属于 ROCm HSA runtime 用户态忙循环，不是 vLLM Python 调度器。
- 上游 vLLM `#41964` 在 `0.21.0` 修复了 gfx1201 场景；本机 gfx1151 在 vLLM `0.31.0` 上仍复现。

**处置**
- 当前有效：vLLM `0.20.1` + `GPU_MAX_HW_QUEUES=1`（compose/Helm 已默认）。
- 备选：`ROCBLAS_USE_HIPBLASLT=0`。
- 无效：`VLLM_SLEEP_WHEN_IDLE`（0.20.1/0.31.0 无该配置）、`async_scheduling=false`、单独 `enforce_eager=true`。
- vLLM `0.31.0` 未解决本机问题，暂不升级；保留旧镜像 digest 可回滚。

**预防**
- 对 EngineCore 空闲 CPU 做监控（>80% 且 GPU 0% 持续 10 分钟）。
- 关注 vLLM `#41964` / ROCm `#5706`；升级前先在 gfx1151 复测空闲 CPU。

**记录**：`docs/records/inference/2026-10-20-rocm-enginecore-idle-cpu.md`

## 11. 计算节点磁盘持续增长 / 同一基模重复下载

**现象**
- 多次部署不同模型后 `/data/models` 持续增长；同一基模在不同端点重复下载。
- 根盘接近 100%，Docker 镜像/构建缓存/匿名卷占用大。

**根因**
- 旧缓存路径含 `endpoint_id`，同一基模按端点各存一份。
- `MinioFetcher.download` 每次全量下载，无 manifest 命中、无完成标记、无锁。
- 缺少 TTL/LRU/容量/磁盘水位 GC。
- Docker 未使用镜像、build cache、dangling volume 未定期回收。

**处置**
- 共享缓存：`/data/models/cache/v1/{base,lora}/<tenant>/<key>`，key=`URI + _manifest.json 摘要`；原子下载 + 文件锁。
- GC：默认 `200GiB / 14 天 / 85%-75%`，保护当前加载模型。
- 旧目录用 `deploy/scripts/cleanup-legacy-model-cache.sh --yes` 清理（先 dry-run）。
- 紧急 Docker 清理：`docker builder prune -a -f`、`docker image prune -a -f`、`docker volume prune -f`。

**预防**
- 部署后检查 `[MODEL CACHE] hit`；磁盘 >85% 触发 LRU，>95% 拒绝新下载。
- 定期审计 `docker system df` 和 `/data/models/cache`。

**记录**：`docs/records/inference/2026-10-20-model-cache-shared-gc.md`

## 登录被踢/频繁要求登录

- 确认网关 `GATEWAY_AUTH_*` 配置与部署版本一致。
- 检查 401 来源：平台会话过期应走 `/auth/refresh`；推理 API Key 401 不应清除平台登录。
- 查看浏览器 `maas_refresh` Cookie 是否存在（HttpOnly）。
- 用户禁用/改密/角色变更后 refresh 返回 401 属于预期；已有 access token 最长 30 分钟后失效。
- 撤销接口 403：检查 admin-service 与网关 `MAAS_INTERNAL_TOKEN` 是否一致。


## 唤醒 vLLM 端点报 `unsupported MLX architecture` / `ollama create failed`

**现象**：唤醒 `engine=vllm` 端点时，错误中出现 `ollama create failed`、`transferring model` 或
`unsupported MLX architecture: model "Qwen2ForCausalLM"`。

**根因**：inference-worker 短暂离线时，serving 回退到仍在线的 legacy `model-server-1`（Ollama），
把 vLLM 规格错误下发给 Ollama。MLX 报错只是 Ollama 导入 HF safetensors 的下游症状。

**修复**：

- 运行时通过 `runtimeCapabilities.backends` 声明引擎能力；
- serving 按端点 `engine` 过滤兼容节点，禁止 vLLM/transformers 回退到 legacy Ollama；
- 无兼容 worker 时保持 cold/creating，等待兼容节点上线；
- 错误文本清理 ANSI 控制字符和下载进度帧后再入库/展示。

**排查**：查看 serving `[HUB TASK ASSIGN] nodeId=` 是否指向 `model-inference-worker-*`，而不是
`model-server-*`。

> 运行时需为 `model-server:0.2.6` / `model-inference-worker:0.2.6` 或 `vllm-0.2.6` 及以上，旧镜像不会上报 `backends`。

## 部署推理服务提示 GPU 显存不足，但当前没有推理请求

**现象**：vLLM 启动时报 `Free memory on device ... is less than desired GPU memory utilization`，
而此时只有图像生成服务在线、没有图像任务在跑。

**根因**：imagegen-worker 任务结束后默认常驻模型；旧镜像没有空闲卸载，也没有手动释放入口。
vLLM 未显式配置 `gpu_memory_util` 时按约 0.92 预分配，二者叠加会失败。

**处理**：

- 图像生成页顶部或 `/gpu` 资源页点击「释放模型显存」，确认 worker 空闲后立即卸载；
- 使用 `imagegen-worker:rocm-0.1.12` 及以上，默认 `IMAGEGEN_IDLE_TTL_S=900`；同模型连续任务直接复用，不再重复加载；专用卡可设 `0` 常驻。
- 共享 GPU 上创建推理端点时显式设置 `gpu_memory_util`（7B 模型建议 0.45~0.55），不要依赖 auto；
- `model-inference-worker:vllm-0.2.8` 起加载前会检查可用显存，失败时直接提示释放入口，不再只抛 vLLM 原始错误。

## 文生图报错：`基模变体不可调度或缺少入口地址`

**现象**：提交生图时返回 `基模变体不可调度或缺少入口地址: <variantId>`。

**根因**：

- 变体本身可能已是 `ready/allow`，但 `entry_path` / `entry_digest` 为空；
- 多文件 diffusers 模型（如 Qwen-Image）没有单一入口权重，扫描器不会把某个 `.safetensors` 选为 entry；
- serving 旧的 `HttpBaseModelCatalogClient` 强制要求 `downloadUri + entryDigest`，因此把目录变体误判为不可调度。

**当前处理（2026-10-23 起）**：

- 变体可调度但无单一入口时，serving 使用 `storagePrefix` 作为 worker 输入目录；
- 使用 `sha256:variant-<variantId>` 作为稳定 `baseDigest`；
- worker 共享缓存 key 同时包含 S3 manifest 摘要，目录内容变化仍会形成新缓存；
- 单文件变体仍优先使用扫描器给出的 `entryPath/entryDigest`。

**验证**：

```bash
# 变体应为 ready/allow，且有 storagePrefix
docker exec maas-postgres psql -U maas -d maas -x   -c "select id,status,disposition,storage_prefix,entry_path,entry_digest
      from base_model.model_asset_variant where id=<variantId>"
```

提交任务后任务响应应包含：

```text
baseModelUri = s3://.../main/
baseDigest   = sha256:variant-<variantId>
```

若 `storagePrefix` 也为空，则属于资产数据缺失，需要重新扫描/补齐变体，而不是修改入口地址。

## 生图加载时系统内存耗尽 / 整机失去响应

**现象**：提交 Qwen-Image 等大模型任务后，Python 进程内存快速上涨，系统可用内存耗尽、Swap 满，worker heartbeat 超时或整机失去响应；杀掉 Python 进程后恢复。

**根因**：

- Qwen-Image 权重约 30.9 GiB；
- iGPU 的统一显存来自系统 RAM，`rocm-smi` 可能显示约 35 GiB，但 `docker stats` 只看到较小 cgroup 占用；
- 64 GiB 主机同时运行平台 Java 服务、Trino、Speech 等，剩余可用内存不足；
- worker 原实现只检查 GPU 显存，没有检查主机 `MemAvailable` / cgroup 余量，加载峰值会拖死系统。

**当前保护（2026-10-23 起，imagegen-worker 0.1.19；默认关闭，可按节点开启）**：

- 加载前检查：
  - `/proc/meminfo` `MemAvailable`；
  - cgroup `memory.max`、`memory.current`、`memory.stat.inactive_file`；
  - cgroup 工作集 = `memory.current - inactive_file`，避免把可回收 page cache 当成已占用；
- 估算需求：
  ```text
  模型分阶段峰值（或模型体积 × IMAGEGEN_HOST_MEMORY_FACTOR）
  + max(HOST_RESERVE_MB, CGROUP_RESERVE_MB)
  ```
- 主机与 cgroup 各自检查，取有效余量的较小值；不满足时返回 `MEMORY_INSUFFICIENT`（不再误报 `GPU_OOM`），消息包含主机/容器实际余量与建议动作。
- 默认 `IMAGEGEN_MEMORY_GUARD_ENABLED=false`；开启时默认 `FACTOR=1.15`、`RESERVE_MB=4096`、`CGROUP_RESERVE_MB=4096`。
- **生成参考图（Qwen image conditioning）不要复用 19 GiB 文本生图预算**：2026-10-27 Spike 实测单图参考 GPU peak 约 37.4 GiB、双图约 44.4 GiB；cgroup 读数不能单独代表 iGPU/统一内存占用。详见 `docs/records/imagegen/2026-10-27-qwen-generation-reference-spike.md`。

**处理建议**：

1. 先释放已驻留图像模型；
2. 停止不必要的重负载服务，或把 Qwen 放到专用节点；
3. 64 GiB 节点建议默认使用 SDXL（约 6.5 GiB），Qwen 需要更大内存/独占资源；
4. 不要只提高容器 memory limit；主机总内存不足时仍会变成系统 OOM。
5. 可评估 `MAAS_IMAGEGEN_STAGED_QWEN=true` 的分阶段加载 PoC；该路径要求主机可用内存约 23 GiB（19 GiB 阶段峰值 + 4 GiB 余量），默认关闭。

**检查**：

```bash
free -h
docker stats --no-stream maas-imagegen-worker-1
rocm-smi --showmeminfo vram
docker exec maas-imagegen-worker-1 sh -lc 'cat /sys/fs/cgroup/memory.current /sys/fs/cgroup/memory.max'
```

## 文生图 LoRA 报错：`PEFT backend is required`

**现象**：加载 LoRA 时报：

```text
ValueError: PEFT backend is required for load_lora_weights()
```

**根因**：imagegen-worker 镜像缺少 Python 包 `peft`，不是 LoRA 文件未缓存。

**处理**：

- 使用 imagegen-worker 0.1.20 及以上（已包含 peft 0.21.2）；
- 若自建镜像，确保安装 `peft>=0.14`。

## Turbo 被误判为 adapter / 缓存重复下载

**现象**：选择 `Qwen/Qwen-Image-2.1-Turbo` 后日志出现：

```text
adapter=sha256:variant-...
MODEL CACHE miss kind=lora ...
load_lora(...)
```

**根因**：Turbo 是 `base_model:finetune` 完整模型，旧逻辑把 `base_model:*` 都当 adapter；同时 synthetic digest 导致 base 缓存 miss。

**当前行为**：

- 只有 `base_model:adapter:*` 才按组合模型处理；
- finetune 完整模型使用自身 base checksum；
- 量化 adapter 按原始 URI 识别，不再看缓存目录名。

## 生图任务排队一段时间后失败：`QUEUE_TIMEOUT`

**现象**：第一个生图任务仍在运行，第二个任务进入“排队中”，几分钟后变为失败，错误码 `QUEUE_TIMEOUT`。

**旧行为/根因**：`ImageGenTaskReaper` 默认把 queued 超过 `MAAS_IMAGEGEN_QUEUE_MAX_WAIT_SECONDS=300` 的任务置失败；Qwen 等长任务超过 5 分钟时，后续任务必然被误杀。

**当前行为（2026-10-23 起）**：

- `MAAS_IMAGEGEN_QUEUE_MAX_WAIT_SECONDS=0`，queued 不因等待时间失败；
- 队列上限 `MAAS_IMAGEGEN_QUEUE_MAX_LEN=50`，超过上限才返回 `IMAGEGEN_QUEUE_FULL(42900)`；
- worker 忙碌/离线时任务保留，用户可手动取消；
- worker 租约异常仍由 `lease-seconds`、`max-attempts`、`LEASE_EXPIRED` 处理；
- serving 重启后由 NODE_STATUS 心跳恢复 busy，避免把新任务派给正在生成的 worker。

**排查**：

```bash
curl -s http://localhost:18080/api/v1/imagegen/queue/status
```

重点看 `queued`、`running`、`workerCount`、`idleWorkers`、`busyWorkers`、`oldestQueuedSeconds`、`maxQueueLen`。

**回滚**：设置 `MAAS_IMAGEGEN_QUEUE_MAX_WAIT_SECONDS=300` 后，queued 仍会超时失败。注意旧行为可能误杀长任务后的排队任务。

## 推理 worker 反复重连：`WsPayloads has no attribute RuntimeCapabilities`

**现象**：容器启动后 serving 反复打印 `ws closed ... status=1011`，worker 日志出现：

```text
connection lost: type object 'WsPayloads' has no attribute 'RuntimeCapabilities'
```

**根因**：`RuntimeCapabilities` 是 `maas_runtime.protocol` 的模块级模型，不是 `WsPayloads` 的内部类；
误用 `WsPayloads.RuntimeCapabilities` 会在鉴权成功后构造 NODE_REGISTER 时抛错并断开。

**修复/确认**：使用 `model-server:0.2.6`、`model-inference-worker:0.2.6` 或 `vllm-0.2.6`（已修正并补单测）。
排查时把容器日志重定向到 `/tmp` 后只取尾部/关键字，避免长日志占满终端上下文。

## node-agent 更新后在线但控制面显示离线

**现象**：节点上的 `maas-node-agent` 容器正常运行、注册日志正常，但控制面节点状态为 `offline`；
node-service 日志反复出现：

```text
[NODE WS] handle NODE_AGENT_HEARTBEAT failed
DataIntegrityViolationException: value too long for type character varying(64)
```

**根因**：组件对账把带 digest 的镜像引用写入 `node_component.tag`（如
`rocm-0.1.11@sha256:...`），超过 `varchar(64)`；心跳事务因此回滚，`touchHeartbeat` 未生效。

**修复**：

- node-service 单组件对账使用独立 `REQUIRES_NEW` 事务，坏组件不再拖垮心跳；
- `tag` 只保留版本部分，digest 写入 `image_digest`；`tag` 列扩到 128；
- 发布含该修复的 node-service 后，节点无需重建即可在下次心跳恢复在线。

## arm64 节点提示没有 node-agent 新版本

**根因**：目标 node-agent manifest 缺少 `linux/arm64`，但更新检测只比较版本号。

**处理**：

- 发布 node-agent 时必须为 `linux/amd64,linux/arm64`：
  ```bash
  BASE_IMAGE=python:3.12-slim bash deploy/scripts/build-components.sh \
    --role node-agent --tag <ver> \
    --platform linux/amd64,linux/arm64 \
    --registry registry.example.com:15000 --push
  bash deploy/scripts/check-agent-platforms.sh
  ```
- 新版本 node-service 会返回 `reason=no_arch_image`，前端显示“无 arm64 构建”，而不是“已是最新”。
- 自更新会先校验目标镜像架构；helper 启动失败会保留旧 agent，新容器启动失败会回滚旧镜像。

## Java 微服务内存高 / 容器无限制

**现象**：`top` 看到某个 Java 进程 RSS 很高，但服务可能仍正常；容器没有 `mem_limit`，JVM 也没有 `-Xmx`。

**定位**：

```bash
docker inspect <container> --format '{{.Name}} {{.HostConfig.Memory}}'
docker exec <container> sh -lc 'cat /sys/fs/cgroup/memory.current; cat /sys/fs/cgroup/memory.peak'
```

- 2026-10-23 已确认 `maas-image-service` 曾 peak 约 13.15 GB；Full GC 后降到约 1 GB。
- image-service 启动 GC 曾用 `listAll()` 加载 647 MB `image_artifact` 大字段，已改为 `listSummaries()` 摘要查询。

**修复基线**：

- JVM：全局 `InitialRAMPercentage=5`、`MaxRAMPercentage=50` + 容器 `mem_limit`（见 `deploy-env.md`「Java 微服务内存基线」）；model/serving/training/dataset 使用 60% 堆 + G1 周期回收。
- image-service 4G、serving 5G、model/node 3G、training/dataset 4G、medium 2G、light 1G；`memswap_limit=mem_limit`。
- Hikari：全局 `6/2`，image-service `8`，`maxLifetime=20m`、`keepaliveTime=5m`。
- 监控：`/actuator/prometheus`（JVM/GC/Hikari）+ cAdvisor RSS；告警组 `java-runtime`。

**Hikari `connection closed/timeout`**：先看 PostgreSQL 可用性、连接数、慢查询和网络；不要用调大堆内存掩盖。

## 对话会话一直“正在回复” / 图片一直生成中

**先确认是否有孤儿任务**：

```bash
docker exec -e PGPASSWORD=maas maas-postgres psql -U maas -d maas -c \
  "SELECT id,conversation_id,status,stage,updated_at FROM chat.chat_turn WHERE status IN ('accepted','running');"
docker exec -e PGPASSWORD=maas maas-postgres psql -U maas -d maas -c \
  "SELECT id,conversation_id,status,progress,provider_task_id FROM chat.chat_image_task WHERE status IN ('queued','running');"
```

- `chat-service` 启动时会自动把遗留 running turn 置为 `CHAT_TURN_ORPHANED`；超过 5 分钟无进展的 turn 也会自动失败。
- 图片任务每 5 秒按 `provider_task_id` 对账；provider 成功后自动补附件、消息与 `media.completed`，重启不需要手工重跑。
- 若图片仍不出现，先点前端“刷新状态”；再看 `chat-service` 的 `[CHAT IMAGE] reconcile` 日志和 serving 任务状态。
- 不要直接删除会话；先撤销托管、取消图片、等待/终止 turn，否则会触发事件写入失败。

### 语音 worker 停止导致 TTS/ASR unavailable

- 先确认容器状态：
  ```bash
  docker ps -a --format '{{.Names}}\t{{.Status}}' | grep -E 'speech-(tts|asr)'
  ```
- 一次性恢复：
  ```bash
  bash deploy/scripts/ensure-speech-workers.sh
  ```
- 建议通过 cron/systemd timer 每分钟执行该脚本；脚本只拉起 stopped/missing worker，不重启健康容器。
- Chat capabilities 会在 10s 缓存后恢复；会话头“语音服务暂不可用 · 重试”可手动刷新。

## imagegen 在 CPU 上运行（2026-11-01）

**现象**：

- `top` 中 python `RES` 很高、`%CPU` 超过 1000%；
- `rocm-smi` 显示 `VRAM 0% / GPU 0%`；
- imagegen 日志出现 `device=cpu`，注册能力 `gpuType=none`。

**根因**：

imagegen 容器启动时没有叠加 `docker-compose.gpu.yml`，`/dev/kfd`、`/dev/dri` 未透传，PyTorch 回退 CPU。常见触发方式是手工执行：

```bash
docker compose --profile imagegen up -d imagegen-worker
```

缺少 `-f docker-compose.gpu.yml`。

**处理**：

```bash
cd deploy/docker-compose
docker compose -f docker-compose.yml -f docker-compose.gpu.yml \
  --profile imagegen up -d --force-recreate imagegen-worker
```

验证：

```bash
docker inspect maas-imagegen-worker --format '{{json .HostConfig.Devices}}'
docker exec maas-imagegen-worker ls -l /dev/kfd /dev/dri
docker exec maas-imagegen-worker python -c \
  "import torch; print(torch.cuda.is_available(), torch.cuda.device_count())"
```

**实测对照**：

| 状态 | CPU/RAM | GPU/VRAM |
|---|---|---|
| CPU 回退 | `%CPU ~1101%`，`RES ~26.7GiB` | `VRAM 0% / GPU 0%` |
| GPU 正常 | 生成后 `CPU ~0.01%`，容器内存 `6.49GiB` | `VRAM ~36.1GiB` |

**防复发**：

- `deploy-runtime.sh` 自动叠加 GPU overlay；
- imagegen 启动自动带 `--profile imagegen`；
- GPU overlay 强制 `MAAS_IMAGEGEN_DEVICE=cuda`、`MAAS_IMAGEGEN_REQUIRE_GPU=true`；
- 部署后自动检查设备与 `torch.cuda.is_available()`。

## translation-llm-worker 显存未纳管（2026-11-01）

**现象**：

- 启动中文翻译并加载 1.8B 模型后，`/gpu` 出现约 `12.3 GiB` 未纳管显存；
- `translation-llm-worker` 容器内部 `torch.cuda` 正常，模型可翻译；
- `check-gpu-workloads.sh` 仍显示 integrated。

**根因**：

`translation-llm-worker` 已接入 `GpuLeaseClient`，但 compose 默认关闭了
`TRANSLATION_LLM_GPU_LEASE_ENABLED`，模型加载不申请 RESIDENCY 租约。
旧守卫只检查源码是否存在 `GpuLeaseClient`，未检查部署默认值。

**处理**：

```bash
cd deploy/docker-compose
docker compose -f docker-compose.yml -f docker-compose.gpu.yml \
  --profile translation up -d --force-recreate translation-llm-worker
docker exec maas-translation-llm-worker env | grep TRANSLATION_LLM_GPU_LEASE_ENABLED
```

应输出 `true`。加载模型后确认租约：

```bash
curl -s http://localhost:18080/api/v1/gpu-leases?state=ACTIVE \
  -H "Authorization: Bearer $TOKEN"
```

应出现 `taskId=translation:...`、`leaseType=RESIDENCY`。

**防复发**：

- compose 与 `.env.example` 默认 `TRANSLATION_LLM_GPU_LEASE_ENABLED=true`；
- `apps.sh` 在 GPU 节点自动叠加 `docker-compose.gpu.yml`；
- `check-gpu-workloads.sh` 校验租约 env 默认值，禁止“代码接入但默认关闭”。


## GPU 租约互相排队 / imagegen 10s timeout（2026-11-01）

**现象**

- imagegen 已加载时，translation 申请 `12288 MiB` 进入 QUEUED，5 分钟后 `GPU lease queue timeout`；
- translation 已加载时，imagegen 申请 `38388 MiB` 报 `TimeoutError: timed out`；
- 客户端失败后，服务端仍可能创建租约，形成延迟租约/孤儿租约；
- translation 卸载时 `release failed ... timed out`，随后租约 `ORPHANED`。

**根因**

1. `GpuLeaseService.reservedByDevice/All` 只用精确 `taskId` 判断已加载租约；
   node-agent 容器 `taskId` 是 `platform:imagegen-worker`，租约是
   `imagegen:imagegen-worker-1:sha256:...`，永远匹配不上，导致已加载显存被重复扣减。
2. `translation-llm-worker` 曾缺少 `maas.managed`/`maas.component_id` 标签，
   node-agent 不把该容器纳入 inventory，已加载租约仍被当作未加载预留。
3. `GpuLeaseService.acquire` 曾在同步锁内执行最多 `30 × 500ms` 的驱逐/库存轮询，
   而 `GpuLeaseClient` 固定 `timeout=10s`；客户端先超时，服务端后创建租约。
4. 客户端只捕获 `HTTPError/URLError`，`TimeoutError` 直接穿透到任务层。

**处理（已内置）**

- translation/imagegen 等 GPU compose 服务必须带 `maas.managed`/`maas.component_id` 标签；
- 租约容量计算使用容器名/组件 ID/运行时类型的包含关系识别已加载租约；
- `acquire` 无容量立即入队，驱逐由 `promoteQueued` 在锁外后台推进；
- 客户端 HTTP 超时默认 `60s`，可用 `GPU_LEASE_HTTP_TIMEOUT_S` 覆盖；
- 超时统一转 `GpuLeaseError`（含 `GPU_LEASE_GOVERNOR_TIMEOUT`），POST 幂等重试；
- 超时后按 `taskId` 查询活跃租约，避免延迟创建变成孤儿；
- release 有限重试，失败由 reaper 兜底；
- 管理面支持取消 QUEUED 租约。

**验证**

```bash
bash deploy/scripts/check-gpu-workloads.sh
curl -s http://localhost:18080/internal/gpu/leases/by-task?taskId=...   -H "X-Internal-Token: $MAAS_INTERNAL_TOKEN" -H "X-Tenant-Id: 0"
```

观察 `maas.gpu.lease.operation` 指标与 `/gpu` 页面：imagegen/translation 可共存，
不应出现共享容量下的双向驱逐或任务失败后新增租约。


## 翻译模型驻留显示“未上报”（2026-11-01）

**现象**

- `/gpu/allocations` 中 `translation-hy-mt2-1.8b` 租约为 `RESIDENCY`，
  但实际资源显示“未上报”，无法计算实际消耗。

**根因**

translation-llm-worker 只写 `gpu_lease`，没有上报 `/internal/gpu/task-context`；
调度器只有 `translationContext` 兜底，缺少 `actual_vram_mb/peak_vram_mb`。

**修复**

- 模型加载前后采样设备已用显存，记录本次加载增量；
- 驻留期间随 GPU lease 心跳周期上报 task-context；
- 卸载时上报 finished 上下文；
- vLLM 主进程的 `torch.cuda.memory_allocated()` 不能代表 EngineCore 实际占用，
  因此使用加载前后设备 used 差值，避免把 parent 的 0 MiB 当作实际值。

**验证**

```sql
SELECT task_id, actual_vram_mb, peak_vram_mb
FROM gpu.gpu_task_context
WHERE task_id='translation:translation-hy-mt2-1.8b';
```

实测 `actual_vram_mb≈11804`，GPU 页面显示“任务上报”，实际约 11.5 GiB / 预算 12 GiB。

## 翻译模型释放显示“未确认” / 最终 ORPHANED（2026-11-01）

**现象**

- 翻译模型空闲卸载日志已显示 `released leaseId=... observedMb=11980`；
- GPU 页面仍显示“释放未确认”，约 2 分钟后变成 `ORPHANED`。

**根因**

设备实际下降为 `11970 MiB`，worker 观测值为 `11980 MiB`；释放对账直接要求
`drop >= observedMb`，10 MiB 的采样/舍入差异导致永远不满足，最终超时转孤儿。

**修复**

`releaseTargetMb` 使用 `observedMb - releaseDropThresholdMb`（默认 256 MiB）
作为对账阈值，吸收采样噪声；仍保留 observed/baseline 异常时的安全回退。

**验证**

```bash
SELECT actualDropMb FROM (VALUES (11970)) t(actualDropMb);
```

释放事件应出现 `released` / `release verified`，不再经过 `orphaned`。

## 翻译异步 job 超过 30s 未 fallback / 一直 RUNNING（2026-11-02）

**现象**

- `GET /api/v1/translation/jobs/{id}` 长时间停在 `RUNNING`；
- `mode=high` 或 LLM 冷启动时，imagegen 批次任务仍在执行；
- 预期 30s 后 `fallbackUsed=true`，实际没有 CPU 结果。

**根因**

1. fallback 若按 `fast` 候选选择，`en->zh-CN` 的 fast 候选同时含有 LLM，fallback
   可能再次进入 LLM 锁，等原请求完成；
2. 交互 demand 只负责提示 imagegen 让出，不是显存租约 token，不能直接当准入凭据；
3. deadline 配置只对异步 job 生效，同步短文本仍按原超时/fallback 语义。

**处理（0.1.15 起）**

- 异步 job 超时后调用 `ModelManager.translate_cpu()`，只选择
  `argos/opus/m2m100`，显式跳过 `llm`；
- `fallbackReason=GPU_TOKEN_TIMEOUT`，`fallbackChain` 首项为 `gpu-wait/timeout`；
- 默认 `TRANSLATION_JOB_GPU_DEADLINE_SECONDS=30`；
- 需要关闭时设置 `TRANSLATION_JOB_CPU_FALLBACK_ENABLED=false`。

**验证**

```bash
docker exec -i maas-translation-service python - <<'PY'
import json, urllib.request
job='<jobId>'
print(json.load(urllib.request.urlopen(
    f'http://127.0.0.1:8010/api/v1/translation/jobs/{job}'))['data']['result'])
PY
```

预期 `engine=argos`（或其它非 LLM 引擎）、`fallbackUsed=true`、
`fallbackReason=GPU_TOKEN_TIMEOUT`。服务日志应出现：

```text
event=translation.job fallback=gpu_timeout jobId=... deadlineS=30.0
```

> 临时把 deadline 设为 `1` 可验证强制回退；验证后必须恢复 `30`。
