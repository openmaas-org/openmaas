# AI-MaaS 部署指南（管理面 / 运行时分离）

本目录支持两种部署形态：

- **单机模式**：管理面 + 运行时 + 前端开发服务器，全部在一台机器（根 `docker-compose.yml`）。
- **分离模式**：管理面部署在管理节点，运行时部署在算力节点（`management/` 与 `runtime/`）。

> 单一事实源：管理面定义在 `compose/management.yml`，运行时定义在 `compose/runtime.yml`；
> 根 `docker-compose.yml` 与 `management/`、`runtime/` 入口均通过 Compose `include` 复用，避免重复维护。

## 目录结构

```
deploy/docker-compose/
├── docker-compose.yml          # 单机聚合入口（include 管理面 + 运行时 + maas-web）
├── .env.example                # 单机模式环境变量
├── ports-mapping.md            # 端口映射表
├── compose/
│   ├── management.yml          # 管理面（中间件 + 7 服务 + 网关）
│   └── runtime.yml             # 运行时（Ollama + 5 运行时）
├── management/                 # 分离模式·管理面入口
│   ├── docker-compose.yml
│   ├── .env.example
│   └── README.md
├── runtime/                    # 分离模式·运行时入口
│   ├── docker-compose.yml
│   ├── .env.example
│   └── README.md
├── scripts/
│   ├── deploy-management.sh    # 部署管理面
│   ├── deploy-runtime.sh       # 部署运行时
│   └── setup-overlay-network.sh# （可选）Swarm overlay
├── docker-compose.e2e.yml      # E2E 覆盖（命名卷）
├── docker-compose.gpu.yml      # GPU 覆盖（ROCm 透传，作用于 runtime 的 ollama）
├── docker-compose.moto.yml     # 对象存储（Silo）替身（moto）覆盖
└── initdb/                     # PostgreSQL 首次初始化（单库 maas + 各服务 schema）
```

## 严格禁止：日常栈加载 E2E overlay

**禁止在日常/开发/演示/生产栈使用 `docker-compose.e2e.yml`。** 该 overlay 会把 PostgreSQL/对象存储（Silo）/Nacos/Redis 切换为空命名卷，导致业务表缺失、服务报 `relation does not exist`、前端菜单加载失败。

日常启动只允许：

```bash
cd deploy/docker-compose
docker compose up -d --build
```

E2E overlay 只允许在独立项目名、独立环境和独立数据卷中运行：

```bash
docker compose -p maas-e2e -f docker-compose.yml -f docker-compose.e2e.yml up -d
```

故障记录见 `docs/records/incidents/2026-11-05-postgres-e2e-overlay.md`。

## 单机模式

公开 CPU 体验优先使用仓库根脚本（不依赖内部 registry）：

```bash
bash deploy/scripts/quickstart.sh
```

等价手工步骤：

```bash
cd deploy/docker-compose
bash ../../deploy/scripts/quickstart.sh --dry-run  # 生成 .env.quickstart 并校验
bash ../../deploy/scripts/build-maven-deps.sh --tag 0.2.0
bash ../../deploy/scripts/build-base.sh --vendor cpu --tag 0.2.0
docker compose --env-file .env.quickstart \
  -f docker-compose.yml -f docker-compose.quickstart.yml up -d --build
curl http://localhost:18080/actuator/health  # 网关
# 前端开发服务器：http://localhost:5173
```

完整内部开发栈：

```bash
cd deploy/docker-compose
cp .env.example .env
docker compose up -d --build
```

## 分离模式

### 管理节点

```bash
cd deploy/docker-compose
bash scripts/deploy-management.sh
# 记录输出的管理节点 IP，供算力节点使用
```

### 算力节点

```bash
# 将 deploy/docker-compose 目录同步（或仅 runtime/ + compose/runtime.yml）到算力节点
cd deploy/docker-compose
cp runtime/.env.example runtime/.env
vi runtime/.env        # 设置 MANAGEMENT_HOST=<管理节点IP>（MAAS_ADVERTISE_HOST=<算力节点IP>）
bash scripts/deploy-runtime.sh
```

GPU（AMD ROCm）透传：

`deploy-runtime.sh` 会自动检测 `/dev/kfd`、`/dev/dri` 和 `rocm-smi`：

- 检测到 AMD ROCm：自动叠加 `docker-compose.gpu.yml`，并启用 `--profile imagegen`；
- 自动设置 `RENDER_GID`；
- 启动后校验 imagegen 容器设备与 ROCm torch，失败则退出；
- 未检测到 GPU：按 CPU 模式启动，不启用 imagegen。

需要手工等价启动时：

```bash
cd deploy/docker-compose/runtime
docker compose -f docker-compose.yml -f ../docker-compose.gpu.yml   --profile imagegen up -d --build
```

> `docker-compose.gpu.yml` 为 `ollama/model-trainer/model-compressor/imagegen-worker/model-inference-worker` 等透传 `/dev/kfd`、`/dev/dri` 与 `video` 组，并注入 `HIP_VISIBLE_DEVICES`（默认 0）/`HSA_OVERRIDE_GFX_VERSION`。imagegen 额外强制 `MAAS_IMAGEGEN_DEVICE=cuda` 与 `MAAS_IMAGEGEN_REQUIRE_GPU=true`。

## 端口说明

所有宿主机暴露端口统一为「原端口 + 10000」，详见 `ports-mapping.md`。要点：

- 网关 `8080 → 18080`；Silo（MinIO 兼容）`9000/9001 → 19000/19001`；Nacos `8848/9848 → 18848/19849`；
  PostgreSQL `5432 → 15432`；Redis `6379 → 16379`；model-ollama-worker `8000 → 18000`。
- Java 业务服务（8081-8087）**不映射到宿主机**，仅管理面内网。
- 运行时为 WS 出站客户端，`model-puller` 等**不监听端口**。
- `maas-web`（5173）为单机开发服务器，不在端口体系中。

> Silo 已开启 `MINIO_PROMETHEUS_AUTH_TYPE=public`，供 `/api/v1/stats/storage` 匿名读取集群容量指标（仪表盘“空闲 / 总容量”）。如需关闭，可在 `compose/management.yml` 移除该环境变量（仪表盘将回退为仅显示已用量）。

## 回滚

```bash
# 停止单机栈
cd deploy/docker-compose && docker compose down
# 停止管理面 / 运行时（分离模式）
cd management && docker compose down
cd runtime && docker compose down
```

> 迁移提示：管理面/运行时持久化数据目录默认指向 `deploy/docker-compose/docker_data/`（bind），
> 分离部署跨机器时需自行同步该目录或改用共享存储/命名卷。

> 环境变量完整说明见 `docs/ref/deploy-env.md`（共享根变量 `MAAS_HOST_IP`、统一密钥 `MAAS_SECRET_KEY`）。

## App Plane（可选应用）

Core 的 `docker compose up -d` 不会启动语音/对话等应用服务，也不会拉取应用镜像。

```bash
# 查看应用
bash deploy/scripts/apps.sh list

# 启用 speech（profiles: speech）
bash deploy/scripts/apps.sh enable speech
# 等价：docker compose --profile speech up -d

# 停止 speech，保留数据
bash deploy/scripts/apps.sh disable speech

# 启用对话示范应用（profiles: chat；M0.0 文本链路）
bash deploy/scripts/apps.sh enable chat
# 等价：docker compose --profile chat up -d
# 外部 LLM：在 .env 设置 MAAS_CHAT_LLM_API_KEY / _BASE_URL / _MODEL

# 启用翻译组件（profiles: translation；CPU）
bash deploy/scripts/apps.sh enable translation
# 等价：docker compose --profile translation up -d
# 模型目录：TRANSLATION_MODEL_DIR，需包含 manifest.json 与 Argos 包数据
```

分离部署时，在 `management/` 或 `runtime/` 目录使用同一 profile；`COMPOSE_FILE` 可覆盖脚本默认文件。

- 应用注册表：`deploy/apps/apps.yaml`
- 注册表校验：`bash deploy/scripts/check-apps.sh`
- 应用数据：`maas-app`（前缀 `outputs/` / `staging/`），与 Core 桶隔离
