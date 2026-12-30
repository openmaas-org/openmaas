# AI-MaaS Helm Chart（骨架）

> 目标：M1 私有化部署起点。默认拉起控制面 + 内置 PostgreSQL/Redis/Silo（MinIO 兼容）/Nacos；运行时默认关闭，按节点启用。

## 1. 前置条件

- Kubernetes 1.27+，Helm 3.12+
- 可访问镜像仓库；默认 `global.imageRegistry=registry.example.com:15000`
- 默认 StorageClass 可用，或在 `global.storageClass` 指定
- 运行时节点需按引擎安装 GPU device plugin（如 AMD GPU operator / NVIDIA device plugin）

## 2. 快速开始

```bash
cd deploy/helm/maas

# 必填 secrets（生产用 external secret / sealed-secrets 管理）
helm upgrade --install maas . -n maas --create-namespace \
  --set secrets.dbPassword='<db-password>' \
  --set secrets.minioSecretKey='<minio-secret>' \
  --set secrets.jwtSecret='<jwt-secret>' \
  --set secrets.maasSecretKey='<maas-secret>' \
  --set secrets.bootstrapToken='<bootstrap-token>' \
  --set secrets.adminInitialPassword='<initial-admin-password>' \
  --set global.hostIp='<node-ip>' \
  --set global.publicHost='<public-host>:18080' \
  --set global.registryHost='<registry-host>:15000' \
  --set global.minioPublicEndpoint='http://<public-host>:19000'
```

```bash
kubectl -n maas get pods
kubectl -n maas port-forward svc/maas-gateway 18080:8080
```

首次登录 `admin` / `ADMIN_INITIAL_PASSWORD`，登录后强制改密。

## 2.1 时区（海外部署）

默认 `global.timezone: "Asia/Shanghai"`。海外部署可设置为 `UTC` 或当地 IANA 时区（如 `Europe/London`、`America/Los_Angeles`）：

```bash
helm upgrade --install maas . -n maas --set global.timezone=UTC
```

- 渲染到通用 ConfigMap 的 `TZ`/`MAAS_TZ`（控制面 Java 与运行时 Pod 通过 `envFrom` 继承），以及内置 PostgreSQL 的 `TZ`/`PGTZ`、Redis/Silo/Nacos 的 `TZ`。
- 部署时区影响日志、配额/计量日界、成本中心月、统计与 Cron；前端绝对时间按浏览器本地时区显示。
- 运行时节点上的组件容器需在管理面卸载重部署后才应用新时区。
- 详见 `docs/ref/deployment-timezone.md`。

## 3. 外部基础设施

默认内置 PG/Redis/Silo（MinIO 兼容）/Nacos。使用外部服务时：

```yaml
infra:
  postgresql: { enabled: false }
  redis: { enabled: false }
  minio: { enabled: false }
  nacos: { enabled: false }
global:
  externalPostgresHost: "pg.example.com"
  externalRedisHost: "redis.example.com"
  externalMinioHost: "minio.example.com"
  externalNacosHost: "nacos.example.com"
```

外部服务需预先创建 `maas` 库及 schema（见 `deploy/docker-compose/initdb/01-create-schemas.sql`）。

## 4. 启用运行时

```yaml
runtime:
  enabled: true
  workloads:
    model-puller: { enabled: true }
    model-inference-worker:
      enabled: true
      nodeSelector: { maas.ai/gpu: "amd" }
```

运行时是 WS 出站客户端，需能访问网关 `/ws/*` 与对象存储（Silo）。GPU 资源示例：

```yaml
resources:
  limits:
    amd.com/gpu: "1"
```

GGUF 使用独立可选 worker（避免与 GPTQ/AWQ 底座 glibc 冲突）：

```yaml
runtime:
  enabled: true
  workloads:
    model-compressor: { enabled: true }
    model-compressor-gguf: { enabled: true }
```

`model-compressor-gguf` 不申请 GPU，仅承接 `gguf` 方法；普通 worker 承接 `gptq/awq/prune`。

架构例外：`serving-service`/`compress-service` 发布 amd64+arm64；`maas-gateway`、`model-compressor`、`model-compressor-gguf` 当前为 amd64（ROCm/上游限制）。

## 5. 当前边界

- 骨架未包含：HPA/PDB/NetworkPolicy/ServiceMonitor、备份恢复、镜像 registry 内置部署。
- 内置 PG/Silo/Nacos 为单副本，适合试用；生产请接外部高可用服务。
- `image-service` 需可访问 `global.registryHost` 对应的镜像仓库；骨架默认
  `MAAS_IMAGE_CATALOG_STRICT=false`，生产应挂载 `/app/images/catalog.lock.yaml` 或恢复 strict。
- `scheduler-service` 默认关闭 mail health（`MANAGEMENT_HEALTH_MAIL_ENABLED=false`），接入 SMTP 后按需开启。
- 运行时引擎镜像需自行发布并在 `runtime.workloads.*.image` 指定。

## 6. 已验证

- k3s 单节点 smoke：控制面 15/15 ready，PG/Redis/Silo/Nacos Running，PVC 4/4 Bound。
- Traefik Ingress + 自签 TLS：HTTP/HTTPS health 200，HTTPS 登录成功。
- GPU 调度语义：节点标签 + `amd.com/gpu` capacity，Pod 正确调度；容量耗尽时 Pending。
- 真实 AMD GPU device plugin + runtime 镜像：`torch.cuda.is_available()=True`，GPU matmul 成功。
- K8s 内完整 serving 端点：vLLM worker 加载 Qwen3-0.6B，网关 Chat 成功，stop 释放显存。
- 详见 `docs/records/helm/2026-10-19-helm-smoke.md`。

## 7. 校验

永久校验入口（不要求预先安装 Helm）：

```bash
bash deploy/scripts/check-helm.sh
```

脚本会优先使用系统 `helm` / `HELM_BIN`，否则由 `ensure-helm.sh` 下载固定版本
`3.16.4` 到本地缓存 `~/.cache/openmaas/helm/` 并校验 sha256，执行 `helm lint` 与
`helm template`（含 runtime workload 与 ingress 渲染）。

等价的显式命令：

```bash
helm lint . --set secrets.dbPassword=x --set secrets.minioSecretKey=x \
  --set secrets.jwtSecret=x --set secrets.maasSecretKey=x \
  --set secrets.bootstrapToken=x --set secrets.adminInitialPassword=Admin@12345
helm template maas . -n maas ... > /tmp/maas.yaml
```

## 8. App Plane（可选应用）

默认只安装 Core；语音等应用默认关闭，不创建 Deployment/Service/资源。

```bash
helm upgrade --install maas . -n maas \
  --set appPlane.speech.enabled=true
```

- `appPlane.speech.enabled=false` / `appPlane.chat.enabled=false` / `appPlane.translation.enabled=false` 时不渲染对应应用资源。
- 启用后只创建应用资源，Core 版本/资源不变。
- 对话示范应用：`--set appPlane.chat.enabled=true --set secrets.chatLlmApiKey=<key>`；默认 `jvm-light`，不占 GPU；前端入口为 `/apps/chat`（M0.0 已接入）。
- 当前 Helm 会按 `appPlane.speech.asrWorker/ttsWorker` 渲染 worker；模型目录使用 hostPath（ASR 需 GPU 资源，TTS 需 Kokoro 缓存），启用前请先准备节点目录。
- 应用桶 `maas-app`（前缀 `outputs/` / `staging/`） 需在启用流程中初始化。
- 翻译组件 `appPlane.translation.enabled=false` 默认关闭；启用前需准备模型目录（manifest.json + Argos packages），使用 PVC `translation-models` 或指定 `appPlane.translation.modelVolume.existingClaim`。
