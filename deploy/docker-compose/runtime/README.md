# 运行时（runtime）

Ollama 引擎 + 5 个 Python 运行时（puller / trainer / server / compressor / dataset-importer）。
定义位于 `../compose/runtime.yml`，本入口通过 `include` 复用。

运行时为 **WS 出站客户端**，不依赖 Nacos/Redis/PostgreSQL；仅需可达管理面的：
- 网关 WS：`ws://<MANAGEMENT_HOST>:18080/ws/{runtime,training,serving,compress,dataset}`
- Silo S3（MinIO 兼容）：`<MANAGEMENT_HOST>:19000`

## 端口

| 服务 | 宿主机端口 |
|---|---|
| model-ollama-worker | 18000 (OpenAI/SSE 兼容 HTTP) |
| ollama / puller / trainer / compressor / importer | 不暴露 |

## 启动

```bash
cp .env.example .env
# 必改：MANAGEMENT_HOST=<管理节点IP>；MAAS_ADVERTISE_HOST=<算力节点IP>
docker compose up -d --build
```

或使用脚本：`bash ../scripts/deploy-runtime.sh`。

## 启用 ModelScope 拉取（可选）

`model-puller` 默认仅支持 HuggingFace；ModelScope 为**可选依赖**，未安装时拉取 MS 模型会
报 `modelscope not installed`（不影响 HF 拉取）。启用步骤：

1. ModelScope 默认启用（`INSTALL_MODELSCOPE=true`）；如不需要可设为 `false`；
2. 重建 puller 镜像：`docker compose up -d --build model-puller`；
3. 按需调整（省略即用默认）：

   | 变量 | 默认 | 说明 |
   |---|---|---|
   | `MODELSCOPE_ENDPOINT` | `https://modelscope.cn` | ModelScope 来源端点（可指向私有镜像） |
   | `MODELSCOPE_CACHE` | `/data/modelscope` | MS 下载缓存（已挂载命名卷 `maas-modelscope-cache`） |
   | `MODELSCOPE_OFFLINE` | `false` | `true` 时仅用本地缓存，不联网 |
   | `MODELSCOPE_TOKEN` | 空 | 全局 MS token；任务级可用 `secretRef` 覆盖 |

> 也可在已运行的容器内临时安装验证：`docker exec maas-model-puller pip install modelscope`。
> `PULLER_DRY_RUN=true` 可开启 dry-run：仅校验来源/仓库与文件清单、不实际下载。

## 健康检查（model-inference-worker）

`model-inference-worker` 启动即监听 HTTP，提供三层探针：

| 端点 | 语义 | 说明 |
|---|---|---|
| `GET /healthz/live` | 存活 | 进程在即 200 |
| `GET /healthz/ready` | 就绪 | 模型已加载 200，否则 503（未就绪不打流量） |
| `GET /healthz/startup` | 启动宽限 | 关键依赖初始化完成 200 |

compose 已配置 liveness healthcheck：`test=curl -f /healthz/live`、`interval=30s`、`timeout=10s`、`retries=3`、**`start_period=300s`**（给基模下载留 5 分钟宽限，避免启动期被误杀）。k8s 请另配 `readinessProbe=/healthz/ready`、`startupProbe=/healthz/startup`。

> 其余运行时约定（未在本入口落地 healthcheck）：`model-ollama-worker` Liveness+Readiness；`model-puller`/`model-compressor`/`dataset-importer` 任务型仅 Liveness；`model-trainer` Liveness+Startup(300s)。

## GPU（AMD ROCm）

```bash
docker compose -f docker-compose.yml -f ../docker-compose.gpu.yml up -d --build
```

`docker-compose.gpu.yml` 会为 `ollama` / `model-ollama-worker` / `model-trainer` / `model-compressor` /
`model-inference-worker` 透传 `/dev/kfd`、`/dev/dri` 并加入 `video` 组，同时注入环境变量：

| 变量 | 默认 | 说明 |
|---|---|---|
| `HIP_VISIBLE_DEVICES` | `0` | 可见 GPU 序号（逗号分隔） |
| `HSA_OVERRIDE_GFX_VERSION` | 不注入 | 仅当宿主机已设置时透传（如 MI200 设 `10.3.0`） |
| `MAAS_BACKEND_DEFAULT` | `gpu` | 训练运行时默认 backend（`auto/gpu/cpu/dry-run`） |
| `MAAS_BACKEND` | `vllm` | model-inference-worker 固定 vLLM 后端 |
| `MAAS_VLLM_GPU_MEM_UTIL` | 空（auto） | 显式设置才覆盖 vLLM 自动显存预算；端点 `configJson.gpu_memory_util` 优先 |
| `GPU_MAX_HW_QUEUES` | `1` | ROCm HSA 硬件队列数；gfx1151 设 1 可规避空闲 100% CPU 忙循环 |
| `IMAGEGEN_IMAGE` | `maas/imagegen-worker:0.1.0` | 文生图运行时镜像（profile=imagegen） |
| `IMAGEGEN_BACKEND` | `diffusers` | 文生图引擎：diffusers/auto/dry-run |
| `IMAGEGEN_DEVICE` | `auto` | 文生图设备：auto/cpu/gpu/rocm/cuda |
| `IMAGEGEN_DTYPE` | `auto` | 文生图精度：auto/float16/bfloat16/float32 |
| `IMAGEGEN_OUTPUT_BUCKET` | `maas-app` | 默认出图输出桶（Step 4 上传） |
| `MODEL_CACHE_MAX_BYTES` | `214748364800` | 共享模型缓存上限（200GiB） |
| `MODEL_CACHE_BASE_TTL_DAYS` | `30` | 基模未使用保留天数 |
| `MODEL_CACHE_ADAPTER_TTL_DAYS` | `7` | 适配器未使用保留天数 |
| `MODEL_CACHE_HIGH_WATERMARK` | `85` | 磁盘高水位，触发 LRU |
| `MODEL_CACHE_LOW_WATERMARK` | `75` | 磁盘低水位 |

真实 GPU 训练/量化需替换基础镜像（在 `runtime/.env` 设置）：

```bash
SERVER_BASE_IMAGE=rocm/pytorch:latest
TRAINER_BASE_IMAGE=rocm/pytorch:latest
COMPRESSOR_BASE_IMAGE=rocm/pytorch:latest
```

vLLM 推理 worker 使用独立的 GPU 镜像与底座（默认已固定到实测 release commit）：

```bash
INFER_GPU_IMAGE=registry.example.com:15000/maas/model-inference-worker:vllm-0.2.15@sha256:53b62dc4504906bb1f69889e7ed982a40554066a65c265b9a536e5979d41c9cf
INFER_GPU_BASE_IMAGE=public.ecr.aws/q9t5s3a7/vllm-release-repo:11c6f3c16ed78ff5-rocm-base
```

GGUF / llama.cpp 使用独立 overlay（与 vLLM 互斥，不能同节点同时启动）：

```bash
docker compose -f docker-compose.yml -f ../docker-compose.llamacpp.yml up -d --no-deps model-inference-worker
```

> 非 GPU 主机请勿加载 `docker-compose.gpu.yml` / `docker-compose.llamacpp.yml`（`devices` 不存在会导致启动失败）。

### 启用真实 LoRA 训练（Phase 2）

`model-trainer` 默认 dry-run；真实训练需 `[train]` 依赖（torch/transformers/peft/datasets），
并让任务 `hyperparams.backend` 为非 `dry-run`。

**方式 A（推荐，构建期固化）**：在 `runtime/.env` 设置开关后重建镜像：

```bash
# CPU：安装 CPU 版 torch + 训练依赖
INSTALL_TRAIN_DEPS=true
TORCH_INDEX_URL=https://download.pytorch.org/whl/cpu
# GPU(ROCm)：基础镜像自带 torch，仅补装其余依赖
# TRAINER_BASE_IMAGE=rocm/pytorch:latest
# INSTALL_TRAIN_DEPS=true
docker compose -f docker-compose.yml -f ../docker-compose.gpu.yml build model-trainer   # GPU
docker compose build model-trainer                                                       # CPU
docker compose up -d model-trainer
```

**方式 B（临时）**：容器内直接安装（重建即失效）：

```bash
docker compose exec model-trainer pip install torch transformers peft datasets accelerate
```

若依赖缺失，运行时会记录 `[TRAINER NOTICE] 训练依赖缺失，回退 dry-run` 并继续产出占位产物（不中断）。

## 单机模式说明

单机模式下无需使用本入口，直接使用根 `../docker-compose.yml`（运行时与管理面同网络，
`MANAGEMENT_HOST`/`MANAGEMENT_WS_PORT`/`MANAGEMENT_S3_PORT` 走默认服务名与容器端口）。


## App Plane：Speech ASR（可选）

```bash
SPEECH_ASR_MODEL_DIR=/path/to/sensevoice-small \
  docker compose --profile speech up -d speech-asr-worker
```

模型目录需包含 SenseVoiceSmall 的 `model.pt`、`config.yaml`、`am.mvn` 等文件；以只读方式挂载到 `/models/sensevoice-small`。


## App Plane：Speech TTS（可选）

```bash
KOKORO_CACHE_DIR=/path/to/kokoro-cache \
  docker compose --profile speech up -d speech-tts-worker
```

Kokoro 权重缓存挂载到 `/models/kokoro-cache`；CPU 16 线程，默认不启动。
