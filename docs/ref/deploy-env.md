[简体中文](./deploy-env.md) | [English](./deploy-env.en.md)

# 部署环境变量规范（唯一事实源）

> 适用：`deploy/docker-compose`（单机与分离部署）。所有值均有 compose 默认；生产务必覆盖口令与密钥。
> 约定：**只改共享根变量 `MAAS_HOST_IP`，其余对外地址自动派生**。

## 一、共享根变量（只改这里）

| 变量 | 默认 | 说明 |
|---|---|---|
| `MAAS_HOST_IP` | 无（必填） | 控制面对外可达的宿主机 IP（如 `192.0.2.10`） |
| `MAAS_PUBLIC_PORT` | `18080` | 控制面（网关）对外端口；多实例同主机时各实例独立 |
| `MAAS_PUBLIC_BASE_URL` | 空 | 可选：反向代理/标准域名的对外基础地址；空=按当前请求 Host + `MAAS_PUBLIC_PORT` 派生 |
| `MAAS_PLATFORM_INSTANCE_ID` | Quickstart 随机生成 | 平台实例标识；同源多实例会话/存储隔离 |
| `MAAS_REGISTRY_PORT` | `15000` | 内置 registry 对外端口 |

派生（一般无需设置）：

| 变量 | 派生自 | 用途 |
|---|---|---|
| `MAAS_PUBLIC_HOST` | `${MAAS_HOST_IP}:${MAAS_PUBLIC_PORT}` | 一键接入命令基址 |
| `MAAS_REGISTRY_HOST` | `${MAAS_HOST_IP}:${MAAS_REGISTRY_PORT}` | 节点/组件镜像 registry |
| `MAAS_REGISTRY_PUBLIC_URL` | 空（按请求 Host 派生） | 镜像详情展示的本地仓地址；反向代理可显式设置 |
| `MAAS_ADVERTISE_HOST` / `SERVING_ADVERTISE_HOST` | `${MAAS_HOST_IP}` | 分离部署时对外通告地址 |
| `MANAGEMENT_HOST` / `MAAS_ADMIN_URL` / `MAAS_MINIO_ENDPOINT` | `${MAAS_HOST_IP}` 或服务名 | 算力节点连接管理面（runtime/.env） |

> 分离部署：算力节点 `deploy/docker-compose/runtime/.env` 设置 `MANAGEMENT_HOST=<管理节点IP>`，其余保留服务名默认。

### 推理运行时端口

| 变量 | 默认 | 说明 |
|---|---|---|
| `IMAGEGEN_IMAGE` | `registry.example.com:15000/maas/imagegen-worker:rocm-0.1.65@sha256:d2d2e56f17974fee636c4a88d2913f6008668ca0fc93b3b1435ac7c907e8cb14` | 文生图运行时镜像（AMD ROCm；新增条件参考图输入） |
| `IMAGEGEN_BACKEND` | `diffusers` | 文生图引擎：diffusers/auto/dry-run |
| `IMAGEGEN_DEVICE` | `auto` | 文生图设备：auto/cpu/gpu/rocm/cuda；GPU overlay 默认强制 `cuda` |
| `IMAGEGEN_REQUIRE_GPU` | `true` | GPU overlay 强制要求 ROCm GPU；缺失时 imagegen 启动失败，避免静默回退 CPU |
| `IMAGEGEN_DTYPE` | `auto` | 文生图精度：auto/float16/bfloat16/float32 |
| `IMAGEGEN_MAX_RESOLUTION` | `2048` | worker 能力上报的最大边长；按模型/GPU 显存调整，低于 2048 的节点会拒绝更大目标图 |
| `IMAGEGEN_IDLE_TTL_S` | `180` | 图像模型空闲卸载阈值（秒）；本地 SSD 缓存加载快，默认 3 分钟；`0`=常驻 |
| `IMAGEGEN_STAGED_QWEN` | `false` | Qwen 分阶段加载；开启后按 text_encoder→transformer→VAE 加载/释放。单图条件参考图已支持 staged 路径 |
| `IMAGEGEN_STAGED_QWEN_PEAK_MB` | `19456` | Qwen 分阶段峰值预算（MiB），用于 GPU/cgroup 预检 |
| `IMAGEGEN_QOS_ENABLED` | `true` | imagegen 在 step 边界读取交互 demand 并让出计算 |
| `IMAGEGEN_QOS_URI` | `http://maas-gateway:8080` | 交互 demand 服务地址 |
| `IMAGEGEN_QOS_YIELD_MAX_S` | `120` | 单次让出上限，避免 batch 饿死 |
| `IMAGEGEN_QOS_YIELD_BUDGET_S` | `180` | 一个窗口内累计让出预算（秒） |
| `IMAGEGEN_QOS_YIELD_WINDOW_S` | `900` | 累计预算统计窗口（秒） |
| `IMAGEGEN_QOS_YIELD_COOLDOWN_S` | `60` | 预算耗尽后强制推进窗口（秒） |
| `IMAGEGEN_QOS_MIN_QUANTUM_STEPS` | `5` | 两次让出之间至少推进的步数 |
| `IMAGEGEN_QOS_POLL_S` | `0.5` | 让出轮询间隔（秒） |
| `MAAS_IMAGEGEN_CONDITION_AREA` | `512` | staged Qwen 条件图编码面积边长；可选 512/1024，需与质量/显存一起评估 |
| `IMAGEGEN_STAGED_Z_IMAGE` | `false` | Z-Image 分阶段加载；text_encoder→transformer→VAE |
| `IMAGEGEN_STAGED_Z_PEAK_MB` | `13312` | Z-Image 分阶段峰值预算（MiB） |
| `IMAGEGEN_QWEN_CPU_OFFLOAD` | `false` | Qwen 全量模式启用 `enable_model_cpu_offload`（iGPU 收益有限） |
| `IMAGEGEN_MEMORY_GUARD_ENABLED` | `false` | 加载前检查主机/cgroup 内存，避免大模型拖死整机 |
| `IMAGEGEN_HOST_MEMORY_FACTOR` | `1.15` | 主机内存需求 = 模型体积 × factor + reserve |
| `IMAGEGEN_HOST_MEMORY_RESERVE_MB` | `4096` | 主机内存安全余量（MiB） |
| `IMAGEGEN_CGROUP_MEMORY_RESERVE_MB` | `4096` | imagegen-worker cgroup 最低剩余（MiB） |
| `IMAGEGEN_GPU_LEASE_ENABLED` | `false` | 启用 imagegen GPU residency 租约 |
| `IMAGEGEN_GPU_GOVERNOR_URI` | `http://maas-gateway:8080` | GPU Governor 内部地址（经网关） |
| `IMAGEGEN_GPU_LEASE_TTL_S` | `600` | imagegen residency 租约 TTL（秒） |
| `IMAGEGEN_GPU_LEASE_HEARTBEAT_S` | `60` | imagegen residency 续租周期（秒） |
| `GPU_BREAK_GLASS_MAX_BUDGET_MB` | `8192` | GPU break-glass 静态预算上限（MiB） |
| `GPU_GOVERNOR_HEADROOM_MB` | `4096` | Governor 准入显存安全余量（MiB）；break-glass 可跳过 |
| `GPU_LEASE_HEARTBEAT_STALE_MS` | `180000` | 租约心跳失联判定（毫秒）；启动宽限期后仍无心跳标记 ORPHANED |
| `GPU_UNMANAGED_THRESHOLD_MB` | `1024` | 未纳管告警阈值（MiB） |
| `GPU_UNMANAGED_CHECK_INTERVAL_MS` | `60000` | 未纳管检查周期 |
| `GPU_UNMANAGED_THROTTLE_MS` | `300000` | 未纳管告警节流 |
| `GPU_KNOWN_RESIDENT_CHECK_INTERVAL_MS` | `60000` | 已知驻留（RESIDENT_UNLEASED）巡检周期 |
| `GPU_ORPHAN_SUPERSEDE_ENABLED` | `true` | 被同任务/同 worker 新活跃租约替代的孤儿自动闭环 |
| `GPU_ORPHAN_SUPERSEDE_INTERVAL_MS` | `60000` | 孤儿替代巡检周期 |
| `GPU_ORPHAN_AUTO_ACK_ENABLED` | `false` | 超龄孤儿自动确认（仅标记 RELEASED，默认关闭） |
| `GPU_ORPHAN_AUTO_ACK_GRACE_SECONDS` | `1800` | 孤儿自动确认超龄阈值（秒） |
| `GPU_ORPHAN_AUTO_ACK_INTERVAL_MS` | `300000` | 孤儿自动确认巡检周期 |
| `GPU_ORPHAN_AUTO_ACK_REASON` | `auto_orphan_ack` | 自动确认审计原因 |
| `GPU_LEASE_HTTP_TIMEOUT_S` | `60` | GPU 租约客户端 HTTP 超时（秒）；需覆盖 scheduler 驱逐/对账时间 |
| `GPU_AUDIT_REPORT_ENABLED` | `false` | 定时 GPU 审计摘要（默认关闭） |
| `GPU_AUDIT_REPORT_CRON` | `0 5 8 * * *` | 审计摘要 cron |
| `GPU_AUDIT_REPORT_CHANNEL` | `wecom` | 审计摘要渠道：webhook/wecom/email（建议 email） |
| `GPU_AUDIT_REPORT_TARGET` | 空 | 审计摘要目标 URL 或邮箱 |
| `MAAS_WEB_BASE_URL` | 空 | 告警邮件前端链接基址（如 `http://host:5173`，不是网关 18080） |
| `MAAS_GPU_RUNBOOK_URL` | 空 | 告警邮件 Runbook 链接 |
| `MAAS_ENV_LABEL` | 空 | 告警邮件主题/页脚环境标识 |
| `IMAGEGEN_OUTPUT_BUCKET` | `maas-app` | 默认出图输出桶（Step 4 上传） |
| `INFER_IMAGE` | `registry.example.com:15000/maas/model-inference-worker:vllm-0.2.15@sha256:53b62dc4504906bb1f69889e7ed982a40554066a65c265b9a536e5979d41c9cf` | CPU/transformers 推理 worker 镜像（`runtimeCapabilities.backends` 上报） |
| `MAAS_OLLAMA_WORKER_IMAGE` | `registry.example.com:15000/maas/model-ollama-worker:0.2.11@sha256:975ebf9aef94cdd6f7a24225fc8c553446c968fd1656d084ee161ce9d98c9215` | Ollama worker 适配镜像（上报 `ollama/dry-run`；`model-server` 为兼容别名） |
| `MAAS_OLLAMA_WORKER_MODE` | `real` | Ollama worker 模式（real/dry_run） |
| `MAAS_MODELS_CACHE` | `/data/models` | 共享模型缓存根目录（imagegen/vLLM/Ollama） |
| `MAAS_MODEL_CACHE_MAX_BYTES` | `214748364800` | 共享缓存容量上限（默认 200GiB） |
| `MAAS_MODEL_CACHE_BASE_TTL_DAYS` | `30` | 基模缓存 TTL |
| `MAAS_MODEL_CACHE_ADAPTER_TTL_DAYS` | `7` | adapter 缓存 TTL |
| `MAAS_MODEL_CACHE_HIGH_WATERMARK` | `85` | 磁盘高水位 |
| `MAAS_MODEL_CACHE_LOW_WATERMARK` | `75` | 磁盘低水位 |
| `MAAS_MODEL_CACHE_GC_INTERVAL_S` | `21600` | 共享缓存 GC 周期 |
| `MAAS_MODEL_CACHE_GC_ENABLED` | `true` | 是否启用共享缓存 GC |
| `MAAS_MODEL_CACHE_LEASE_TTL_S` | `300` | 缓存 lease TTL |
| `MAAS_MODEL_CACHE_LEASE_HEARTBEAT_S` | `60` | 缓存 lease 续租周期 |
| `MAAS_OLLAMA_GUARD_ENABLED` | `true` | 巡检并卸载绕过 Ollama worker 的驻留模型 |
| `MAAS_OLLAMA_GUARD_INTERVAL_S` | `30` | Ollama 巡检周期（秒） |
| `MAAS_OLLAMA_GUARD_GRACE_CHECKS` | `2` | 连续命中次数后卸载，规避加载竞态 |
| `MAAS_OLLAMA_THINK` | `false` | 是否启用 Ollama thinking；关闭时优先返回 content |
| `MAAS_OLLAMA_IDLE_TTL_S` | `300` | Ollama endpoint 空闲卸载阈值（秒）；0=禁用 |
| `MAAS_GPU_TELEMETRY_ENABLED` | `true` | 上报 idle/cache 事件与 worker 快照（Ollama/imagegen/inference） |
| `MAAS_GPU_STATS_INTERVAL_S` | `60` | worker 可观测性快照上报周期（秒） |
| `MAAS_OLLAMA_WORKER_NODE_ID` | `model-ollama-worker-1` | Ollama worker nodeId |
| `MAAS_ADVERTISE_PORT` | `18000` | Ollama endpoint 对外端口（与宿主映射一致） |
| `MAAS_GPU_ENDPOINT_MAX_WAIT_MS` | `0` | Ollama endpoint 租约等待；0=显存不足立即拒绝 |
| `MAAS_GPU_NODE_ID` | 空 | Ollama worker 目标 GPU 节点 ID；空=scheduler 自动选择；多节点必须设置 |
| `INFER_HTTP_PORT` | `18010` | vLLM worker 宿主映射/对外通告端口；容器内固定监听 `8000`，compose 自动派生 `MAAS_ADVERTISE_PORT` |
| `INFER_GPU_IMAGE` | `registry.example.com:15000/maas/model-inference-worker:vllm-0.2.15@sha256:53b62dc4504906bb1f69889e7ed982a40554066a65c265b9a536e5979d41c9cf` | vLLM ROCm 封装镜像（GPU overlay；含加载前显存预检） |
| `INFER_GPU_BASE_IMAGE` | `public.ecr.aws/q9t5s3a7/vllm-release-repo:11c6f3c16ed78ff5-rocm-base` | vLLM 底座；与 CPU 的 `INFER_BASE_IMAGE` 分离，升级需同步 `engines.yaml` |
| `VLLM_GPU_MEM_UTIL` | 空（auto） | 显式设置才覆盖 vLLM 自动显存预算；端点 `configJson.gpu_memory_util` 优先 |
| `GPU_MAX_HW_QUEUES` | `1` | ROCm HSA 硬件队列数；gfx1151 设 1 可规避空闲 100% CPU 忙循环 |
| `MODEL_CACHE_MAX_BYTES` | `214748364800` | 共享模型缓存上限（200GiB） |
| `MODEL_CACHE_BASE_TTL_DAYS` | `30` | 基模未使用保留天数 |
| `MODEL_CACHE_ADAPTER_TTL_DAYS` | `7` | 适配器未使用保留天数 |
| `MODEL_CACHE_HIGH_WATERMARK` | `85` | 磁盘高水位，触发 LRU |
| `MODEL_CACHE_LOW_WATERMARK` | `75` | 磁盘低水位，回收到此值以下 |
| `MODEL_CACHE_GC_INTERVAL_S` | `21600` | GC 周期（秒） |
| `MODEL_CACHE_LEASE_TTL_S` | `300` | 共享缓存 lease 有效期（秒） |
| `MODEL_CACHE_LEASE_HEARTBEAT_S` | `60` | lease 续租周期（秒） |
| `MAAS_SERVING_CHAT_MAX_TOKENS` | `8192` | 聊天请求输出上限的服务端硬上限；端点 `configJson.max_tokens` 与请求值均受此限制 |
| `MAAS_SERVING_ROUTE_ROLLBACK_ENABLED` | `true` | Canary 自动回滚调度开关 |
| `MAAS_SERVING_ROUTE_JUDGE_URI` | 空 | 外部 OpenAI 兼容 judge 根地址；空=关闭 |
| `MAAS_SERVING_ROUTE_JUDGE_MODEL` | 空 | judge 模型名；空=关闭 |
| `MAAS_SERVING_ROUTE_JUDGE_SAMPLE_RATE` | `0.01` | judge 抽样率；gatePolicyJson.qualitySampleRate 可覆盖 |
| `MAAS_SERVING_ROUTE_ALERT_EMAIL` | `MAAS_ALERT_MAIL_FROM` | Canary 回滚邮件目标；默认使用 GPU 告警邮箱 |
| `MAAS_SERVING_ROUTE_ALERT_WEBHOOK` | 空 | Canary 回滚 webhook URL |
| `MAAS_SERVING_ROUTE_ALERT_WEBHOOK_SECRET` | 空 | webhook HMAC-SHA256 签名密钥（`X-MaaS-Signature`） |
| `MAAS_SERVING_ROUTE_ALERT_WEBHOOK_ATTEMPTS` | `3` | webhook 最大尝试次数 |
| `MAAS_SERVING_ROUTE_ALERT_WEBHOOK_BACKOFF_MS` | `1000` | 重试退避基数（毫秒） |
| `MAAS_SERVING_CONSOLE_DAILY_LIMIT` | `500` | 平台体验入口每用户每日请求上限（Redis 计数）；`0`=关闭；超限返回 `42901` |
| `MAAS_SERVING_CONSOLE_DAILY_IMAGES` | `100` | 每日图片张数上限；`0`=关闭 |
| `MAAS_SERVING_CONSOLE_DAILY_TOKENS` | `2000000` | 每日 Token 上限；`0`=关闭 |
| `MAAS_SERVING_CONSOLE_DAILY_GPU_SECONDS` | `36000` | 每日 GPU 秒上限；`0`=关闭 |
| `MAAS_IMAGEGEN_QUEUE_MAX_LEN` | `50` | 图像生成 queued 上限（背压） |
| `MAAS_IMAGEGEN_QUEUE_LEASE_SECONDS` | `600` | 图像生成 worker 租约/心跳有效期；大模型加载建议 ≥600 |
| `MAAS_IMAGEGEN_QUEUE_MAX_ATTEMPTS` | `2` | 图像生成任务最大尝试次数 |
| `MAAS_IMAGEGEN_QUEUE_MAX_WAIT_SECONDS` | `0` | queued 最长等待；`0`=不因等待超时失败，直到被领取或取消 |
| `MAAS_IMAGEGEN_RECOVERY_MAX_COUNT` | `3` | worker 重启后任务自动恢复次数上限；耗尽后标记 `WORKER_RESTARTED_EXHAUSTED` |
| `MAAS_IMAGEGEN_RECOVERY_PRIORITY` | `100` | 恢复任务的调度优先级；高于普通 queued，仍低于/不改变业务 priority 的主排序 |
| `MAAS_IMAGEGEN_REAPER_ENABLED` | `true` | 图像生成租约/超时回收开关 |
| `MAAS_IMAGEGEN_REAPER_INTERVAL_MS` | `15000` | 回收周期（毫秒） |
| `MAAS_IMAGEGEN_REAPER_INITIAL_DELAY_MS` | `10000` | 首次回收延迟（毫秒） |
| `MAAS_IMAGEGEN_REAPER_BATCH` | `50` | 单次回收上限 |
| `MAAS_IMAGEGEN_DISPATCH_ENABLED` | `true` | 图像生成自动派发开关 |
| `MAAS_IMAGEGEN_DISPATCH_INTERVAL_MS` | `1000` | 派发周期（毫秒） |
| `MAAS_IMAGEGEN_DISPATCH_INITIAL_MS` | `1000` | 首次派发延迟（毫秒） |
| `MAAS_IMAGEGEN_SLOT_RESERVATION_SECONDS` | `600` | worker 单任务槽位预留时长 |
| `MAAS_IMAGEGEN_TASK_TIMEOUT_SECONDS` | `300` | TASK_ASSIGN 超时 |
| `MAAS_IMAGEGEN_GENERATION_REFERENCE_ENABLED` | `true` | 生成参考图开关；部署默认开启，仍受 Qwen 白名单与 worker 条件能力门控 |
| `MAAS_IMAGEGEN_GENERATION_REFERENCE_MODELS` | `Qwen/Qwen-Image-2.1,Qwen/Qwen-Image-2.1-Turbo` | 允许生成参考图的模型白名单 |
| `IMAGEGEN_OUTPUT_BUCKET` | `maas-app` | 默认出图输出桶 |
| `MAAS_IMAGEGEN_WATERMARK_TEXT` | `AI-MaaS` | worker 水印文字 |
| `MAAS_IMAGEGEN_LOCAL_FILES_ONLY` | `true` | 仅使用本地权重/配置，禁止运行时访问 HF |
| `IMAGEGEN_NSFW` | `false` | worker 是否启用 NSFW 分类器 |
| `IMAGEGEN_NSFW_MODEL_URI` | 空 | NSFW 模型 s3:// 前缀 |
| `IMAGEGEN_NSFW_MODEL_DIGEST` | 空 | NSFW 模型 digest |
| `IMAGEGEN_NSFW_THRESHOLD` | `0.85` | NSFW 拦截阈值 |
| `MAAS_IMAGEGEN_POSTPROCESS_WATERMARK` | `false` | 是否给所有出图加平台水印 |
| `MAAS_IMAGEGEN_POSTPROCESS_NSFW` | `false` | 是否要求 NSFW 检测（分类器未接入时 fail-closed） |
| `MAAS_INFER_LOG_CLEANUP_ENABLED` | `true` | 推理日志保留清理开关 |
| `MAAS_INFER_LOG_RETENTION_DAYS` | `7` | 推理日志按时间保留天数 |
| `MAAS_INFER_LOG_MAX_ROWS` | `200000` | 每个推理端点最大保留行数 |
| `MAAS_INFER_LOG_CLEANUP_INITIAL_MS` | `300000` | 首次清理延迟（毫秒） |
| `MAAS_INFER_LOG_CLEANUP_INTERVAL_MS` | `86400000` | 清理周期（毫秒） |
| `MAAS_CAPTURE_CHILD_LOGS` | `true` | worker 是否采集 vLLM/llama.cpp 子进程日志 |
| `MAAS_LOG_FILE` | `/var/log/maas/inference-worker.log` | entrypoint tee 文件路径（子进程日志来源） |
| `MAAS_COMPRESSOR_IMAGE` | `registry.example.com:15000/maas/model-compressor:0.2.16-cap@sha256:9165e967...` | 普通压缩运行时镜像覆盖（能力上报 `gptq/awq/prune`） |
| `COMPRESSOR_GPTQ_IMAGE` | `registry.example.com:15000/maas/model-compressor:gptq-rocm@sha256:d60b89c6...` | GPTQ/AWQ/SparseGPT 剪枝镜像（`docker-compose.compressor-gptq.yml`，ROCm + llm-compressor） |
| `COMPRESSOR_GGUF_IMAGE` | `registry.example.com:15000/maas/model-compressor:0.2.16-gguf-cap@sha256:ab8d997f...` | 可选 GGUF worker 镜像（profile `gguf`；能力上报 `gguf`） |
| `MAAS_COMPRESSOR_DEVICE_MAP` | `auto` | 压缩模型加载设备映射：`auto/cpu/balanced`；CPU 最省显存但最慢 |
| `MAAS_COMPRESSOR_LOW_CPU_MEM` | `true` | transformers `low_cpu_mem_usage`，降低加载期 CPU 内存峰值 |
| `MAAS_COMPRESSOR_MEMORY_GUARD_ENABLED` | `true` | 加载前检查主机/cgroup 可用内存 |
| `MAAS_COMPRESSOR_HOST_MEMORY_FACTOR` | `1.2` | 预计峰值 = sourceSizeBytes × factor |
| `MAAS_COMPRESSOR_HOST_MEMORY_RESERVE_MB` | `4096` | 主机安全余量（MiB） |
| `MAAS_COMPRESSOR_CGROUP_MEMORY_RESERVE_MB` | `2048` | 容器安全余量（MiB） |
| `INFER_LLAMACPP_IMAGE` | `registry.example.com:15000/maas/model-inference-worker:llamacpp-rocm-0.2.1@sha256:d7219376d9d62d6636e57585159ff27d00b8ce00ca9d7a96410656b93365a1d7` | llama.cpp GGUF 封装镜像（`docker-compose.llamacpp.yml`，与 vLLM 互斥） |
| `INFER_LLAMACPP_BASE_IMAGE` | `llama.cpp:full-rocm@sha256:6e4be154...` | llama.cpp ROCm 底座（已对齐 engines.yaml） |
| `LLAMACPP_NGL` | `999` | llama.cpp GPU offload 层数 |
| `RENDER_GID` | `993` | 宿主 render 组 GID；`/dev/kfd`、`/dev/dri` 权限所需 |
| `HSA_OVERRIDE_GFX_VERSION` | `11.5.1` | gfx1151 必需；其他 AMD GPU 按需覆盖 |


> 已知驻留规则 `910005` 的通知目标存于数据库，不走环境变量；新环境首次启动后需在 GPU 告警页或通过 `PUT /api/v1/gpu-alert-rules/910005` 配置 `channel/target`。审计摘要仍默认关闭。

## 一·补充 时区（TZ / MAAS_TZ）

> 海外部署与验证完整步骤见 @docs/ref/deployment-timezone.md。

| 变量 | 层级 | 默认 | 说明 |
|---|---|---|---|
| `TZ` | compose 服务级（唯一事实源） | `Asia/Shanghai` | 注入所有 compose 服务（管理面 + 运行时 + 中间件）容器时区；影响日志、配额/计量日界、Cron、统计与序列化；`.env` / `runtime/.env` 可覆盖 |
| `MAAS_TZ` | 组件/序列化级 | `Asia/Shanghai` | Compose 服务从 `TZ` 派生（未设 `TZ` 时回退 `MAAS_TZ`）；node-agent 注入给被编排组件；Java `spring.jackson.time-zone`；建议与 `TZ` 同值 |
| `PGTZ` | PostgreSQL 会话 | 同 `TZ` | Compose 内置 PG 客户端/日志时区；Helm 紧随 `global.timezone` |
| `global.timezone` | Helm | `Asia/Shanghai` | 渲染为通用 ConfigMap 的 `TZ`/`MAAS_TZ` 与 Postgres 的 `TZ`/`PGTZ` |
| Quickstart `TZ` | `.env.quickstart` | `Asia/Shanghai` | `quickstart.env.example` 已提供；海外部署改为 `UTC` 或当地 IANA 时区 |

- Compose 时区表达式统一为 `${TZ:-${MAAS_TZ:-Asia/Shanghai}}`；`TZ` 优先、`MAAS_TZ` 为回退。海外全新部署应在首次启动前设置 `TZ`（分离部署需同时设置管理节点与算力节点）。
- 独立算力节点：管理面生成的接入命令会自动携带管理面 `TZ`/`MAAS_TZ`；手工执行安装脚本时请显式传入 `TZ=... MAAS_TZ=...`。
- 已运行环境切换时区：`bash deploy/scripts/apply-timezone.sh --tz <zone> --yes`（写回 env 并重建运行中服务；被编排组件需在管理面重部署；历史日界数据需评估）。
- **前提**：镜像需含 tzdata（`/usr/share/zoneinfo`）；基础/运行时镜像默认包含，旧/精简镜像需重建，否则 `TZ` 不生效。

## 二、加密 / 鉴权密钥（生产必改）

| 变量 | 作用 | 开发默认 | 生产 |
|---|---|---|---|
| `MAAS_SECRET_KEY` | **统一密钥**：系统设置敏感值、智伴 API Key、语音中心 TTS 原文（AES-GCM/PBKDF2） | `dev-maas-secret-change-me` | `install.sh` 自动生成随机 |
| `MAAS_ASSISTANT_SECRET` | 旧变量（回退兼容） | 空 | 可不设 |
| `MAAS_ADMIN_SECRET` | 旧变量（回退兼容） | 空 | 可不设 |
| `GATEWAY_JWT_SECRET` | 网关 JWT 签名 | compose 内置占位 | 自动生成随机 |
| `MAAS_GATEWAY_INTERNAL_URI` | admin-service 调网关内部撤销接口的地址 | `http://maas-gateway:8080` | 按集群服务名覆盖 |
| `MAAS_INTERNAL_TOKEN` | 服务/网关内部接口令牌；撤销会话接口使用 | 空 | **生产必须设置随机值** |
| `GATEWAY_AUTH_*` | Access/Refresh 会话策略 | 见下方环境变量表 | 按安全策略覆盖 |
| `MAAS_REGISTRY_HTTP_SECRET` | registry（distribution）密钥 | 占位 | 自动生成随机 |
| `MAAS_BOOTSTRAP_TOKEN` | 节点接入引导令牌 | `dev-bootstrap-token` | 建议覆盖 |

说明：
- 缺失 `MAAS_SECRET_KEY` 时，智伴/系统设置**禁止保存密钥**并提示配置。
- 旧 `.env` 仍可用 `MAAS_ASSISTANT_SECRET`/`MAAS_ADMIN_SECRET`（自动回退）。

## 三、一键接入（节点编排）

| 变量 | 默认 | 说明 |
|---|---|---|
| `MAAS_PUBLIC_HOST` | 派生 | 一键接入命令 base（宿主机可达） |
| `MAAS_INSTALL_SCRIPT_BASE` | 空 | **留空=控制面托管**（推荐）；仅离线/私有源时改 raw 地址 |
| `MAAS_BOOTSTRAP_TOKEN` | `dev-bootstrap-token` | 接入码 HMAC / 引导令牌 |
| `MAAS_JOIN_TTL_SECONDS` | 生产可配 | 接入码有效期 |
| `MAAS_REGISTRY_SCHEME` | `http` | registry 协议（生产可 `https`） |
| `MAAS_REGISTRY_CA_FILE` | `/app/certs/ca.crt` | TLS 时节点下载 CA |
| `MAAS_RELEASE_TAG` | `0.1.0` | 运行时组件发布批次 fallback；组件实际版本以各 `*_IMAGE` 固定 digest 为准 |
| `MAAS_SERVICE_TAG` | `0.1.4` | Java 管理面/应用服务统一部署版本；由 `build-services.sh` 构建时自动 patch+1，同步 compose 与 Helm |
| `MAAS_SCHEDULER_SERVICE_TAG` | `0.1.5` | scheduler-service 独立版本（V26/QoS API） |
| `MAAS_TRAINING_SERVICE_TAG` | `0.1.6` | training-service 独立版本（QoS checkpoint 抢占） |
| `MAAS_SERVING_CONSOLE_PIPELINE_USER_IDS` | 空 | 流水线账号用户名列表，逗号分隔；平台管理员自动使用高额度，不依赖数字 ID |
| `MAAS_SERVING_CONSOLE_PIPELINE_DAILY_LIMIT` | `2000` | 流水线每日请求上限 |
| `MAAS_SERVING_CONSOLE_PIPELINE_DAILY_IMAGES` | `300` | 流水线每日图片上限 |
| `MAAS_SERVING_CONSOLE_PIPELINE_DAILY_TOKENS` | `8000000` | 流水线每日 Token 上限 |
| `MAAS_SERVING_CONSOLE_PIPELINE_DAILY_GPU_SECONDS` | `360000` | 流水线/特权账号每日 GPU 秒上限（100h） |
| `SPEECH_ASR_VERSION` | `0.1.1` | Speech ASR worker 独立版本；镜像 tag 由 pyproject 版本驱动 |
| `SPEECH_ASR_IMAGE` | `registry.example.com:15000/maas/speech-asr-worker:0.1.1@sha256:870a3f69c6d5f8e57466beec2146fee09016be14ffee49e8b94424882bcb028f` | ASR worker 固定镜像 |
| `SPEECH_TTS_VERSION` | `0.1.0` | Speech TTS worker 独立版本；镜像 tag 由 pyproject 版本驱动 |
| `MAAS_AGENT_IMAGE` | 示例 `…/maas/node-agent:0.4.35@sha256:004896a862624f5e6de6779d69ab5284bbdd9c76352314a3003820f19cf30447` | **node-agent 版本唯一事实源**；一键接入据此注入安装脚本（`INJECTED_AGENT_IMAGE`），脚本禁止硬编码版本；必须为 amd64+arm64 多架构 |

> **镜像扫描器**：必须部署 `maas/image-scanner:*-sec`（含 trivy/syft，`MAAS_SCANNER_IMAGE`）；plain 镜像 `tools=(none)`，image-service 不派发 full 扫描 → 任务长期 pending。

> **node-agent 版本唯一事实源**：`MAAS_AGENT_IMAGE` → `/join-command` 的 `agentImage` → 安装脚本注入 `INJECTED_AGENT_IMAGE`/`INJECTED_AGENT_VERSION`。脚本可用 env/参数覆盖，但**不得内置具体 tag**；校验 `bash deploy/scripts/check-agent-version.sh` 与 `bash deploy/scripts/check-agent-platforms.sh`（必须 amd64+arm64）。多架构策略见 `docs/ref/multi-arch-build.md`（§八/§九）。

行为：`GET /api/v1/nodes/install-script/{file}` 与 `/join-command` 生成节点命令；地址优先级
**`MAAS_PUBLIC_HOST` 配置 > `X-Forwarded-Host` > `Forwarded: host` > `Host`**（网关转发时使用公共主机，避免容器名泄漏）。

## 四、镜像目录与拉取

| 变量 | 默认 | 说明 |
|---|---|---|
| `MAAS_IMAGE_PULL_PLATFORMS` | `linux/amd64,linux/arm64/v8` | 平台集（空=宿主架构） |
| `MAAS_PUBLIC_REGISTRY_MIRROR` | 空 | 公网基础镜像代理：node-service 注入 image-builder 组件 env，构建时把 `docker.io` 透明改写为该 host（`baseImageOrigin=public`；离线/代理友好）；属性 `${maas.node.image-builder.public-registry-mirror}` 可覆盖 |
| `MAAS_MODEL_SCANNER_IMAGE` | 空 | 基模收尾扫描运行时镜像覆盖（默认 `maas/model-scanner:${MAAS_RELEASE_TAG}`） |
| `MAAS_DATASET_IMPORTER_IMAGE` | 空 | 数据导入运行时镜像覆盖（默认 `maas/dataset-importer:${MAAS_RELEASE_TAG}`） |
| `MAAS_PULLER_STREAM_UPLOAD` | `true` | 模型拉取流式直传：源 HTTP 流按分片直传对象存储（Silo，MinIO 兼容），**不落本地盘**（sha256 边传边算）；`MAAS_PULLER_STREAM_PART_MIB`（默认 64）为分片大小 |
| `MAAS_IMAGE_PULL_CONCURRENCY` | `2` | 拉取并发 |
| `MAAS_IMAGE_PULL_STARTER_ON_BOOT` | `true`（样例设 false） | 首启预拉推荐集 |
| `MAAS_IMAGE_PULL_STORAGE_PATH` | `/mnt/zot` | 磁盘水位检查路径 |
| `MAAS_IMAGE_PULL_MIN_FREE_PERCENT` / `_BYTES` | `10` / `5000000000` | 安全水位 |
| `MAAS_IMAGE_SCAN_FAIL_ON` | `off` | 漏洞阈值（critical/high/…） |
| `MAAS_IMAGE_VERIFY_MODE` | `off` | 上游签名校验（off/warn/block） |
| `MAAS_IMAGE_MIRROR_PREFIX` | `public/base` | 本地化仓库前缀 |
| `MAAS_IMAGE_SOURCES_DOCKER_IO` | 空（直连 Docker Hub） | image-service 专用 Docker Hub 上游重写（中国网络可设 `https://docker.m.daocloud.io`）；Docker Desktop registry-mirrors 不生效 |
| `MAAS_IMAGE_NOTIFY_WEBHOOK` | 空 | 拉取/扫描事件通知 |
| `MAAS_IMAGE_UPLOAD_SESSION_DIR` | `/app/uploads`（持久卷） | 分块上传续传会话目录（跨容器重启保留） |
| `MAAS_IMAGE_BUILD_ALLOW_EMULATED` | `true` | 构建调度允许**仿真兜底**：仅当任务无在线空闲原生节点时降级到非原生节点（原生优先；置 `false` 表示宁可等待原生，可能堵死构建） |
| `MAAS_IMAGE_BUILD_EMULATED_MIN_WEIGHT` | `0` | 仿真兜底的最小节点算力权重（0=不限制） |
| `VITE_FILE_SERVICE_URL`（前端） | 空 | 文件内容服务基址：空=同源网关 `/api/v1/files/**`（推荐，兼容远程访问）；配置绝对地址则直连 file-service（需 CORS） |
| `MAAS_FILE_CORS_ORIGINS`（file-service） | `*` | file-service 允许的跨域来源（逗号分隔） |
| `MAAS_FILES_CONTENT_RELAY_ENABLED` | `false` | 是否允许经管理面转发文件正文（base64）；默认关闭，前端用对象存储（Silo）预签名直链 `/files/url` |
| `MAAS_NODE_SERVICE_URL` | `http://node-service:8091` | image-service 查询节点目录（原生可用性/算力权重）的内部地址 |
| `MAAS_DOCKERFILE_FRONTEND`（image-builder） | 空 | 可选：显式 dockerfile 前端镜像 ref（离线环境请指向本地镜像；为空则用 BuildKit 内置前端） |
| `MAAS_BUILDER_CACHE_REF`（image-builder） | `<registry>/maas/cache/builder:buildcache` | buildkit registry 远程缓存（跨节点/持久复用层）；node-service 注入，可经 `maas.node.image-builder.cache-ref` 覆盖 |
| `MAAS_INSTANCE_ID` | `maas-image-service` | 执行器（拉取）实例/容器名称，写入任务与日志 |
| `MAAS_INSTANCE_HOST` | `${MAAS_NODE_NAME:-${HOSTNAME:-${MAAS_HOST_IP}}}` | 执行器所在节点名 |
| `MAAS_NODE_NAME` | 空（回退主机名/IP） | 节点名称（执行器日志展示；K8s 可用 Downward API 注入 pod/node） |

## 五、智伴 / 管理面

| 变量 | 默认 | 说明 |
|---|---|---|
| `ASSISTANT_DEFAULT_PROVIDER` / `_BASE_URL` / `_MODEL` | 见样例 | 智伴默认模型 |
| `ASSISTANT_RETENTION_DAYS` / `_MAX_CONTEXT_MESSAGES` | `90` / `20` | 会话保留/上下文 |
| `MAAS_APP_CHAT_ENABLED` | `false` | 对话示范应用 App Plane 开关（Compose profile `chat` / Helm `appPlane.chat.enabled`） |
| `MAAS_APP_CHAT_DEMO` | `false` | 演示模式：短样本预热、调用详情、小尺寸图片 |
| `MAAS_APP_SPEECH_ENABLED` | `false` | chat 是否探测到语音能力；speech profile 启用时置 `true` |
| `MAAS_APP_IMAGEGEN_ENABLED` | `false` | chat 是否启用文生图入口；存在 GPU worker 时按租户开启 |
| `MAAS_CHAT_LLM_PROVIDER` | `platform` | M0b 产品默认 `platform`；external 需租户确认数据出境 |
| `MAAS_CHAT_LLM_BASE_URL` / `_MODEL` / `_API_KEY` | `https://api.deepseek.com/v1` / `deepseek-chat` / 空 | 平台默认 OpenAI 兼容 LLM；Key 为空时对话明确失败（代码同时兼容 `MAAS_CHAT_PLATFORM_*`） |
| `SPEECH_URI` / `SERVING_URI` | `http://speech-service:8093` / `http://serving-service:8085` | chat 调用的内部服务地址 |
| `ADMIN_URI` | `http://admin-service:8090` | chat 查询同租户用户目录 |
| `SPEECH_ASR_WORKER_URL` / `SPEECH_TTS_WORKER_URL` | `http://speech-asr-worker:8002` / `http://speech-tts-worker:8003` | chat 能力探测检查 worker `/readyz` |
| `SPEECH_RESULT_TTL_HOURS` | `720` | 语音中心任务/转写/音频保留 30 天 |
| `SPEECH_CHAT_RESULT_TTL_HOURS` | `24` | 对话内 ASR/TTS 中间任务保留 1 天 |
| `APP_OUTPUT_BUCKET` | `maas-app` | chat 原始语音/TTS/图片附件桶 |
| `MAAS_CHAT_RETENTION_DAYS` | `30` | 会话/消息/附件保留天数 |
| `MAAS_CHAT_RETENTION_CLEANUP_ENABLED` | `true` | 是否启用保留期清理 |
| `MAAS_CHAT_RETENTION_CLEANUP_INTERVAL_MS` / `_INITIAL_DELAY_MS` / `_BATCH` | `21600000` / `60000` / `50` | 清理周期/首延迟/单批数量 |
| `MAAS_CHAT_IMAGEGEN_MODEL_ID` / `_BASE_MODEL_ID` / `_VARIANT_ID` | `Qwen/Qwen-Image-2.1-Turbo` / `2113639447282003969` / `2113644944907251713` | chat 默认 imagegen 模型 |
| `MAAS_CHAT_IMAGEGEN_WIDTH` / `_HEIGHT` / `_STEPS` | `512` / `512` / `4` | chat 默认图片参数 |
| `MAAS_CHAT_LLM_TIMEOUT_SECONDS` | `90` | 单轮 LLM 总超时（秒） |
| `MAAS_CHAT_TURN_STALE_MINUTES` | `5` | 无进展 turn 判定孤儿并自动失败 |
| `MAAS_CHAT_IMAGEGEN_MAX_AGE_MINUTES` | `120` | 图片排队+生成总时限 |
| `MAAS_CHAT_IMAGEGEN_RECONCILE_INTERVAL_MS` | `5000` | 图片任务对账周期 |
| `SPEECH_ASR_IDLE_UNLOAD_SECONDS` | `900` | ASR worker 空闲卸载模型秒数；0=禁用，下一次请求按需重载 |
| `SPEECH_ASR_JOB_TIMEOUT_SECONDS` | `300` | ASR 单任务超时；超时标记 JOB_TIMEOUT |
| `SPEECH_ASR_MAX_CONCURRENT_JOBS` | `1` | ASR 并发闸门 |
| `SPEECH_ASR_WHISPER_ENABLED` | `true` | 启用 faster-whisper CPU 多语言 ASR |
| `SPEECH_ASR_WHISPER_MODEL` | `small` | faster-whisper 模型名/路径 |
| `SPEECH_ASR_WHISPER_DEVICE` | `cpu` | Whisper 设备；默认 CPU 避免抢占 GPU |
| `SPEECH_ASR_WHISPER_COMPUTE_TYPE` | `int8` | Whisper CPU 计算精度 |
| `SPEECH_ASR_WHISPER_DOWNLOAD_ROOT` | `/models/faster-whisper` | Whisper 本地模型目录；Helm 以 hostPath 挂载 |
| `SPEECH_ASR_GPU_LEASE_ENABLED` | `true` | ASR SenseVoice GPU 租约总开关（CPU 模式自动跳过） |
| `SPEECH_ASR_GPU_GOVERNOR_URI` | `http://maas-gateway:8080` | GPU Governor 内部地址 |
| `SPEECH_ASR_GPU_LEASE_TTL_S` | `600` | ASR 租约 TTL（秒） |
| `SPEECH_ASR_GPU_LEASE_HEARTBEAT_S` | `60` | ASR 租约续租周期（秒） |
| `SPEECH_ASR_GPU_BASE_MB` | `512` | ASR 进程 CUDA context 基础租约（MiB） |
| `SPEECH_ASR_GPU_MODEL_MB` | `2048` | SenseVoice 模型驻留租约（MiB） |
| `SPEECH_ASR_GPU_QOS_ENABLED` | `true` | ASR SenseVoice GPU 路径登记交互 demand；Whisper CPU 不登记 |
| `SPEECH_ASR_GPU_QOS_URI` | `http://maas-gateway:8080` | GPU QoS 内部地址 |
| `SPEECH_ASR_GPU_QOS_TTL_S` | `90` | ASR demand TTL（秒） |
| `SPEECH_ASR_GPU_QOS_HEARTBEAT_S` | `15` | ASR demand 心跳周期（秒） |
| `SPEECH_ASR_GPU_QOS_PRIORITY` | `10` | ASR 交互优先级 |
| `SPEECH_ASR_GPU_QOS_DEADLINE_MS` | `30000` | ASR 请求业务 deadline（毫秒） |
| `SPEECH_LOG_LEVEL` | `INFO` | worker 日志级别；健康检查默认不记录 |
| `SPEECH_TTS_IDLE_UNLOAD_SECONDS` | `900` | TTS worker 空闲卸载模型秒数；0=禁用，下一次请求按需重载 |
| `SPEECH_TTS_JOB_TIMEOUT_SECONDS` | `180` | TTS 单任务超时 |
| `SPEECH_TTS_MAX_CONCURRENT_JOBS` | `1` | TTS 并发闸门 |
| `OPEN_JTALK_DICT_DIR` | `/models/open_jtalk_dic` | Piper 日语音素化 Open JTalk 词典目录 |
| `TRANSLATION_URI` | `http://translation-service:8010` | chat-service 调用翻译服务的内部地址 |
| `TRANSLATION_LLM_TIMEOUT_SECONDS` | `180` | 翻译 LLM 单次超时（含冷启动）；超时后使用 M2M100/Argos CPU fallback |
| `TRANSLATION_M2M100_MODEL_PATH` | `/models/translation/m2m100-418M` | 日韩↔中文 M2M100 CPU 模型目录 |
| `TRANSLATION_M2M100_THREADS` | `4` | M2M100 CPU 线程数 |
| `TRANSLATION_M2M100_MAX_TOKENS` | `256` | M2M100 最大输出 token |
| `MAAS_CHAT_DELEGATION_MODEL_PROFILE_ID` | 空（回退租户默认） | AI 托管代理独立外部模型配置 ID；建议与角色模型分离 |
| `MAAS_SPEECH_WORKER_WATCHDOG_INTERVAL` | `60s` | `ensure-speech-workers.sh` 建议调度周期（由 cron/systemd 配置） |
| `SPEECH_TTS_PIPER_ENABLED` | `true` | 启用 Piper 多语言引擎（当前 48 个音色；GPL-3.0-or-later 运行时） |
| `SPEECH_TTS_PIPER_DIR` | `/models/piper` | Piper ONNX 音色目录（只读挂载；voice 文件名即 voice_id） |
| `SPEECH_TTS_PIPER_MAX_LOADED_VOICES` | `4` | Piper 常驻音色 LRU 上限；超出淘汰最久未用音色，降低内存峰值 |
| `PIPER_VOICES_DIR` | `../../docker_data/speech/piper` | compose 宿主音色目录；用 `deploy/scripts/fetch-piper-voices.sh` 下载 |
| `ADMIN_INITIAL_PASSWORD` | 无（必填） | 首次播种管理员密码，至少 8 位且不得为 `admin`；登录后强制改密 |
| `GATEWAY_PASSWORD` | 空（禁用） | 网关静态账号密码；留空时登录统一走 admin-service，禁止 `admin/admin` 回退 |
| `GATEWAY_AUTH_ACCESS_TTL_SECONDS` | `1800` | Access Token 有效期 |
| `GATEWAY_AUTH_IDLE_SECONDS` | `1800` | Refresh 会话空闲超时，活动刷新时重置 |
| `GATEWAY_AUTH_ABSOLUTE_SECONDS` | `43200` | 非“记住我”绝对会话上限 |
| `GATEWAY_AUTH_REMEMBER_SECONDS` | `604800` | “记住我”绝对会话上限 |
| `GATEWAY_AUTH_COOKIE_SECURE` | `false` | HTTPS 部署必须设为 `true` |
| `GATEWAY_AUTH_COOKIE_SAME_SITE` | `Lax` | Refresh Cookie SameSite |
| `GATEWAY_AUTH_REFRESH_COOKIE` | `maas_refresh` | Refresh Cookie 名；同主机多实例部署必须为每个实例设置唯一值（Quickstart 自动生成） |
| `MINIO_PUBLIC_PORT` | `19000` | 对象存储（Silo）浏览器预签名公网端口；配合当前请求 Host 派生地址 |
| `MINIO_PUBLIC_ENDPOINT` | 空 | 可选：显式对象存储对外地址；空=按请求 Host + `MINIO_PUBLIC_PORT` 派生 |
| `MINIO_IMAGE` | `pgsty/silo:RELEASE.2026-12-16T00-00-00Z` | Silo（MinIO 兼容）标准镜像（固定 tag，不使用 latest/distroless；`MINIO_*` 变量名保持兼容） |
| `MINIO_ACCESS_KEY/SECRET_KEY/BUCKET` | 见样例 | 对象存储凭据与默认桶 |
| `HF_ENDPOINT` / `HF_TOKEN` | `https://hf-mirror.com` / 空 | HF 拉取 |

## 五·补充 多架构构建（节点组件）
| 变量 | 默认 | 说明 |
|---|---|---|
| `MAAS_PLATFORMS` | `linux/amd64,linux/arm64` | 组件多架构平台集 |
| `MAAS_AGENT_PLATFORMS` | 随 `MAAS_PLATFORMS` | node-agent 专用平台集 |
| `MAAS_BASE_VENDOR` | `cpu` | 基础镜像 vendor |

一键：`REGISTRY=<host:port> bash deploy/scripts/build-multiarch.sh`。详见 `docs/ref/multi-arch-build.md`。

## 六、排障速查

| 现象 | 检查 |
|---|---|
| 一键接入命令是容器地址 | `MAAS_HOST_IP` 是否设置；compose：`docker compose config \| grep MAAS_PUBLIC_HOST` |
| 智伴提示未配置密钥 | `MAAS_SECRET_KEY`（或旧 `MAAS_ASSISTANT_SECRET`）是否为空 |
| 节点拉不到镜像 | `MAAS_REGISTRY_HOST` 是否宿主可达；`MAAS_REGISTRY_SCHEME` |
| Docker 起不来（daemon.json 非法） | `sudo bash deploy/scripts/fix-docker-insecure-registry.sh --registry <host:port>`（自动备份/校验/回滚） |
| 磁盘水位拒绝拉取 | `MAAS_IMAGE_PULL_MIN_FREE_PERCENT/BYTES` 与 zot 盘空间 |

## 七、防再退化

- `bash deploy/scripts/check-env.sh`：校验关键变量存在于 `.env.example` 且必填项非空；CI（`.github`/`.gitee`）自动执行。
- 新增 compose 变量时，请同步更新本表与 `.env.example`。

## 容器终端

| 变量 | 默认 | 说明 |
| --- | --- | --- |
| `MAAS_CONTAINER_EXEC_ENABLED` | `true` | 是否允许容器命令/终端执行 |
| `MAAS_CONTAINER_EXEC_MAX_SESSIONS` | `5` | 并发交互终端会话上限 |
| `MAAS_CONTAINER_EXEC_IDLE_TIMEOUT` | `600` | 终端空闲自动断开秒数 |
| `MAAS_CONTAINER_FILE_ENABLED` | `true` | 是否允许容器文件上传/下载 |
| `MAAS_CONTAINER_FILE_MAX_BYTES` | `536870912` | 单文件传输上限（字节，默认 512MB） |

## 组件镜像目录

| 变量 | 默认 | 说明 |
| --- | --- | --- |
| `MAAS_NODE_COMPONENT_CATALOG` | `/app/images/components.yaml` | 组件镜像目录（角色→本地仓路径/默认版本/中英文名） |

## 节点自愈

| 变量 | 默认 | 说明 |
| --- | --- | --- |
| `MAAS_NODE_RECOVER_COOLDOWN_SECONDS` | `300` | 命令超时自动重启 Agent 冷却（秒） |

## 网关限流

| 变量 | 默认 | 说明 |
| --- | --- | --- |
| `GATEWAY_RATELIMIT_ENABLED` | `true` | 是否启用网关限流（需 Redis） |
| `GATEWAY_RATELIMIT_BURST` | `200` | 窗口内请求上限 |
| `GATEWAY_RATELIMIT_WINDOW` | `1` | 窗口长度（秒） |
| `GATEWAY_RATELIMIT_EXCLUDE_PATHS` | `/ws/,/actuator,/internal` | 不限流路径前缀（逗号分隔） |

> 原则：API 限流仅覆盖 REST 业务接口；**长连接 `/ws/**`、健康检查 `/actuator/**`、内部接口 `/internal/**` 不纳入限流**。限流键必须带 TTL（窗口桶）。详见 `docs/ref/troubleshooting.md`、`docs/coding-guideline.md` #10。

## 组件自动注入环境（节点组件）

控制面部署/重建节点组件时自动注入（用户显式 env 优先），派生自 `MAAS_PUBLIC_HOST` + 固定端口：

| 变量 | 值（示例） | 说明 |
| --- | --- | --- |
| `MAAS_NODE_ID` / `MAAS_TENANT_ID` | 目标节点/租户 | 组件身份 |
| `MAAS_BOOTSTRAP_TOKEN` | `MAAS_BOOTSTRAP_TOKEN`（默认 `dev-bootstrap-token`） | **WS 鉴权令牌**（与各 runtime-hub `auth-token` 同源） |
| `MAAS_INTERNAL_TOKEN` | `MAAS_INTERNAL_TOKEN`（默认 `dev-internal-token`） | HTTP 内部接口令牌（builds/scans/组件） |
| `MAAS_ADMIN_URL` | `http://<host>:18090` | 平台设置（admin-service 内部端口；**不经网关**） |
| `MAAS_ADVERTISE_HOST` | 管理面主机 | 组件对外通告地址（Ollama worker endpointUrl 等） |
| `MAAS_HUB_URL` | `ws://<host>:18080/<角色路径>` | 控制面 WS（puller=`/ws/runtime`、trainer=`/ws/training`、server/worker=`/ws/serving`、compressor=`/ws/compress`、dataset=`/ws/dataset`） |
| `MAAS_MINIO_ENDPOINT` | `<host>:19000` | 对象存储 |
| `MAAS_MINIO_ACCESS_KEY/SECRET_KEY/BUCKET` | 取自部署环境（`MINIO_ACCESS_KEY/MINIO_SECRET_KEY`） | 存储凭据/桶；**必须与当前对象存储（Silo，MinIO 兼容）实际 root 凭据一致**（`check-env.sh` 校验） |
| `MAAS_HF_ENDPOINT` / `MAAS_MODELSCOPE_ENDPOINT` | 镜像站 | 拉取源 |
| `MAAS_IMAGE_URL`（image-builder） | `http://<host>:18092` | image-service |
| `MAAS_REGISTRY_URL`（image-builder） | `<host>:15000` | 本地仓库 |
| `MAAS_BUILDER_NODE_ID`（image-builder） | 目标节点 | 构建器身份 |

> 覆盖项（环境变量，均可选）：`MAAS_IMAGE_PUBLIC_URL`、`MAAS_COMPONENT_MINIO_ENDPOINT`、`MAAS_COMPONENT_MINIO_SECURE`、`MAAS_HF_ENDPOINT`、`MAAS_MODELSCOPE_ENDPOINT`。

**dataset-importer（数据集导入，支持 HF / ModelScope）**

| 变量 | 默认 | 说明 |
|---|---|---|
| `MAAS_MODELSCOPE_ENDPOINT` | `https://modelscope.cn` | ModelScope 端点（可换镜像） |
| `MAAS_MODELSCOPE_TOKEN` | 空 | ModelScope 令牌（公开数据集可空，预留私有） |
| `MAAS_HTTP_TOKEN` | 空 | HTTP 源 Bearer Token（与 authorization 二选一） |
| `MAAS_HTTP_AUTHORIZATION` | 空 | HTTP 源完整 Authorization 头（优先） |
| `MAAS_HTTP_ALLOWED_HOSTS` | 空 | 允许访问的主机（逗号分隔）；空=仅公网（SSRF 防护禁内网/环回/元数据） |
| `MAAS_HTTP_HEAD_SIZE` | `false` | 列文件时是否 HEAD 取大小（URL/清单少量时建议开） |
| `MAAS_LOCAL_ALLOWED_ROOTS` | 空 | 本地主机路径白名单（逗号分隔）；空=禁用。需将宿主目录 bind mount 进 `dataset-importer`（建议只读） |
| `MAAS_SFTP_USER` / `MAAS_SFTP_PASSWORD` | 空 | SFTP 默认用户/口令（URL 可带 user） |
| `MAAS_SFTP_KEY_PATH` / `MAAS_SFTP_KEY` | 空 | SFTP 私钥路径 / 私钥内容(PEM) |
| `MAAS_SFTP_ALLOWED_HOSTS` | 空 | 允许的 SFTP 主机（逗号分隔；空=不限制） |
| `MAAS_SFTP_AUTO_ADD_HOST_KEY` | `true` | 是否自动信任主机公钥（生产建议 `false`） |

**数据集 CLI**：`pip install -e runtimes/dataset-cli` 后 `maas-dataset push <path> --dataset-id <id> --gateway <url> --token <token>`（支持目录/多文件、`--include/--exclude`、并发、分片断点续传、`--sha256`）。详见 `runtimes/dataset-cli/README.md`。

**model-scanner（基模拉取后收尾：变体识别/完整性校验/元数据 → 报告）**

| 变量 | 默认 | 说明 |
|---|---|---|
| `SCANNER_NODE_ID` | `scanner-1` | 扫描节点 ID（须与 puller 节点 ID 区分，否则 WS 注册互踢） |
| `MAAS_VERIFY_HASHES` | `true` | 是否复用拉取清单哈希做校验 |
| `MAAS_HASH_MAX_BYTES` | `67108864` | 超过该字节数的文件不重算 sha256（仅比大小） |
| `MAAS_METADATA_MAX_BYTES` | `4194304` | 元数据小文件（config/tokenizer）读取上限 |
| `MAAS_STAGING_DIR` | `/data/scanner` | 临时目录 |
| `MAAS_MAX_CONCURRENCY` | `2` | 每节点并发扫描任务上限 |
| `MAAS_MALWARE_SCAN_ENABLED` | `true` | 是否对 pickle 类格式做恶意扫描 |
| `MAAS_MALWARE_MAX_BYTES` | `268435456` | 超过该字节数的文件跳过并标注（0=不限） |
| `MAAS_ONNX_DEEP_CHECK` | `true` | 是否启用 onnx.checker 深度校验（未装自动降级） |
| `MAAS_ONNX_MAX_BYTES` | `536870912` | 超过该字节数降级为结构级校验 |
| `MAAS_ONNX_CHECK_STRICT` | `false` | `false`=算子/opset 未注册等工具类报错降 `warn`（不阻断）；`true`=严格判 `failed` |
| `MAAS_VARIANT_CONCURRENCY` | `2` | 单任务内多变体并行上限 |
| `MAAS_SANDBOX_AVAILABLE` | `false` | 节点是否具备沙箱能力（随注册上报） |
| `MAAS_SBOM_ENABLED` | `true` | 是否生成 SBOM（CycloneDX 最小实现） |
| `MAAS_PROVENANCE_ENABLED` | `true` | 是否生成权重溯源 JSON（自研） |
| `MAAS_PROVENANCE_KIT_ENABLED` | `false` | 是否调用 provenance sidecar 做血缘识别 |
| `MAAS_PROVENANCE_URL` | `http://provenance:8097` | provenance sidecar 地址 |
| `MAAS_PROVENANCE_MODE` | `metadata` | `metadata`（快）/`weights`（需指纹+算力） |
| `MAAS_CLAMAV_ENABLED` | `false` | 是否启用 ClamAV 扫描（默认关闭；需 ClamAV overlay/profile） |
| `MAAS_CLAMAV_MODE` | `none` | `none`/`inprocess`/`clamd`（`clamd`=隔离守护进程/沙箱；默认关闭） |
| `MAAS_CLAMAV_SOCKET` | `/run/clamav/clamd.sock` | clamd `LocalSocket`（与 scanner 共享卷） |
| `MAAS_CLAMAV_BIN` / `MAAS_CLAMAV_DB_DIR` | `clamscan` / 空 | inprocess 降级模式可执行文件 / 离线病毒库目录 |
| `MAAS_CLAMAV_TIMEOUT_S` | `120` | 单文件 ClamAV 扫描超时 |

> **溯源 sidecar（provenance）**：`compose/runtime.yml` 的 `provenance` 服务默认不启动（profile `provenance`），Python 3.12 +（可选）`cisco-ai-provenance-kit`；`PROVENANCE_ENABLED=true` 并用 `docker compose --profile provenance up -d` 启用。分析结果并入 `_provenance.json.provenanceKit` 并持久化到 `model_asset_variant.provenance_json`（前端变体卡展示血缘/决策/评分）；**仅信息、不影响调度**，无 CLI/指纹时降级 `unavailable`。离线需预置 deep-signal 指纹到 `maas-provenance-db`（`MAAS_DB_ROOT`）。

> **可选沙箱（ClamAV/clamd sidecar）**：`security-clamd` 使用 profile `clamav`，**默认不启动**；默认 `CLAMAV_ENABLED=false`、`CLAMAV_MODE=none`，模型扫描仍执行内置的 pickle/ONNX 等检查，报告标记 `sandbox=unavailable`，不应视为完整病毒扫描通过。
> 仅构建：`bash deploy/scripts/build-clamav.sh`；已部署栈一键构建并启用：`bash deploy/scripts/clamav.sh enable --build`；全新部署：`bash deploy/scripts/quickstart.sh --with-clamav`；停用：`bash deploy/scripts/clamav.sh disable`。
> 沙箱保持 `network_mode: none`（运行期断网）、`read_only`、`cap_drop: ALL`、`no-new-privileges`；镜像 `deploy/clamav/Dockerfile` 基于 `debian:bookworm-slim` 安装 ClamAV，构建期 `freshclam` 预置离线病毒库；socket 统一为 `/run/clamav/clamd.sock`。与 scanner 经共享卷 `/run/clamav` 和 `maas-clamav-db` 协作；启用时 scanner 使用 `CLAMAV_ENABLED=true`、`CLAMAV_MODE=clamd` 并依赖 `security-clamd` 健康。
>
> 离线病毒库：构建 `maas/security-clamd` 时默认执行 `freshclam`（失败即中止）；离线可用 `build-clamav.sh --skip-freshclam` 并挂载预置病毒库。运行期断网；升级病毒库可重建镜像或临时放行执行 `freshclam`。多架构构建使用 `build-clamav.sh --platform linux/amd64,linux/arm64 --registry <registry> --push`。

> 扫描任务在基模拉取成功后由 `base-model-service` 自动创建并下发；无在线 scanner 时保持 `pending`，节点上线后重派。功能开关 `maas.model.asset.scan.enabled`（默认 true）。报告落在模型前缀下 `_report.json`（变体）与 `_scan_report.json`（聚合）。

> 资产健康指标：`GET /api/v1/model-assets/metrics?days=7`（变体状态分布 + 扫描任务 P50/P95 耗时）；运行时能力经 `NODE_REGISTER.runtimeCapabilities`（sandbox/tools）上报，`GET /api/v1/runtime/nodes?runtimeType=model-scanner` 可见。

**基模收尾与许可策略（base-model-service，`maas.model.asset.*`）**

| 键 | 默认 | 说明 |
|---|---|---|
| `maas.model.asset.license.allowed` | `apache,mit,bsd,cc-by,openrail` | 放行白名单（matchType） |
| `maas.model.asset.license.blocked` | 空 | 拒绝黑名单（如 `cc-by-nc` 进入商用租户） |
| `maas.model.asset.license.block-unknown` | `false` | 未声明/未知许可是否直接拒绝（默认仅告警） |
| `maas.model.asset.scan.enabled` | `true` | 拉取成功后是否自动触发收尾扫描（`MAAS_ASSET_SCAN_ENABLED`） |
| `maas.model.asset.retention-days` | `30` | 扫描任务/事件保留天数（`MAAS_ASSET_RETENTION_DAYS`） |

> 判定结果为机器建议、非法律结论。`warn` 变体需管理员人工确认：`POST /api/v1/model-asset-variants/{id}/ack`（`approved=true` 放行 → `ready`；`false` 拒绝 → `blocked`）；仅 `ready` 或 `warn` 且已 ack 的变体可被调度。


**浏览器直传（预签名）**：`dataset-service` / `artifact-service` / `model-service` / `file-service` / `speech-service` / `chat-service` 需 `MINIO_PUBLIC_ENDPOINT`（浏览器可达，LAN/VPN 推荐 `http://minio.example.com:19000`）；对象存储（Silo，MinIO 兼容）需 `MINIO_API_CORS_ALLOW_ORIGIN` 包含 `web.example.com` 等前端来源，并暴露 `ETag`。HTTPS 前端必须使用 HTTPS 对象存储。详见 `docs/ref/minio-domain-access.md`。
| `MAAS_DOWNLOAD_CONCURRENCY` | `8`（部署） | 文件并发数（过高易触发源站 429） |
| `MAAS_IMPORT_TIMEOUT_S` | `0` | 任务总超时（秒）；`0`=不限制 |
| `MAAS_LARGE_FILE_THRESHOLD_BYTES` | `33554432`（32MiB） | ≥ 阈值走流式分片直传（不落盘） |
| `MAAS_PART_SIZE_BYTES` | `16777216`（16MiB） | 分片大小（S3 分片下限 5MiB；Silo/MinIO 兼容） |
| `MAAS_FILE_MAX_RETRIES` | `8` | 单文件（含续传）最大尝试次数 |
| `MAAS_HTTP_READ_TIMEOUT_S` | `600` | 单次 socket 读超时（非整文件时长） |

**base-model-service（基座模型拉取，生命周期对齐 ADR-0013）**

> 变量为 Spring 属性 `maas.pull.*` / `maas.model.pull.*` 的环境映射（relaxed binding）。

| 变量 | 默认 | 说明 |
|---|---|---|
| `MAAS_PULL_DEFAULT_TIMEOUT_SECONDS` | `86400` | 拉取任务默认超时（秒） |
| `MAAS_PULL_WATCHDOG_ENABLED` | `true` | 看门狗开关（RUNNING 超时 → `failed`，非终态可重试） |
| `MAAS_PULL_WATCHDOG_TTL_MS` | `1800000` | RUNNING 无进展判定超时（毫秒，默认 30min） |
| `MAAS_PULL_WATCHDOG_MS` | `60000` | 看门狗巡检间隔（毫秒） |
| `MAAS_PULL_AUTO_RETRY_MAX_ATTEMPTS` | `0` | 失败自动重试上限；`0`=无限（永久错误直接 `abandoned`） |
| `MAAS_PULL_AUTO_RETRY_BACKOFF_SECONDS` | `30` | 自动重试退避（秒） |
| `MAAS_PULL_AUTO_RETRY_MS` | `30000` | 自动重试扫描间隔（毫秒） |
| `MAAS_MODEL_PULL_RETENTION_DAYS` | `30` | 终态任务保留天数（`0`=关闭按龄清理） |
| `MAAS_MODEL_PULL_RETENTION_COUNT` | `20` | 每模型保留终态任务条数 |
| `MAAS_MODEL_PULL_CLEANUP_ENABLED` | `true` | 保留清理开关 |
| `MAAS_MODEL_PULL_CLEANUP_MS` | `3600000` | 清理巡检间隔（毫秒） |

> 语义：终态 = `succeeded/cancelled/abandoned`；`failed` 非终态（自动/手动重试，耗尽→`abandoned`）；`paused` 非终态；事件表 `model_pull_task_event`，时间线读真实事件（`GET /model-pull-tasks/{id}/events`）。

| 变量 | 默认 | 说明 |
|---|---|---|
| `MAAS_BUILDER_NAME` | 组件实例名（node-service 注入） | image-builder 上报的执行器容器名 |
| `MAAS_BUILDER_HOST` | 节点主机名（node-service 注入） | image-builder 上报的节点主机名 |
| `MAAS_BUILDER_INSPECT` | node-service 注入 `true` | image-builder 启用内容扫描 worker |
| `TRIVY_DB_REPOSITORY`（image-builder） | 如 `<host>:15000/maas/trivy-db:2` | 离线漏洞库来源（内网 OCI） |
| `TRIVY_INSECURE`（image-builder） | `true` | 允许 insecure（HTTP）registry |

> 安全叠加镜像：`bash deploy/scripts/build-components.sh --role image-builder --security --registry <host>:15000 --tag <tag> --push`（在 `runtimes/image-builder/Dockerfile.security` 上叠加 trivy/syft/cosign）。离线漏洞库：将 `aquasec/trivy-db:2` 推送为 `<host>:15000/maas/trivy-db:2`，或执行 `deploy/scripts/fetch-trivy-db.sh` 解包后用挂载注入。image-service 按 builder 上报的 `tools` 做节点能力校验（无 trivy 不派发安全扫描）。
| `maas.image.scan.timeout-minutes` | `30` | 扫描僵尸任务回收阈值（image-service） |
| `maas.image.scan.reconcile-ms` | `60000` | 僵尸回收扫描间隔（image-service） |
| `MAAS_BUILDER_SCAN_TIMEOUT` | `1800` | 单次扫描子进程超时（image-builder，秒） |
| `SYFT_REGISTRY_INSECURE_USE_HTTP`（image-builder） | `true` | syft 访问 HTTP registry |
| `maas.image.registry.probe-ttl-ms` | `60000` | 本地仓库探测缓存 TTL（毫秒；<=0 关闭缓存） |

## 组件命名与健康检查

- **命名规范**：按需组件实例名 `<role>-<4位小写十六进制>`（如 `model-puller-123d`；ensure 用 nodeId 稳定派生、手动部署随机）。
- **预置运行时**：`compose/runtime.yml` 默认随管理面启动运行时组件（model-puller/server/trainer/compressor/dataset-importer/model-scanner）与 `scanner`（`platform:scanner`），镜像 tag 取 `MAAS_RELEASE_TAG`。
- **健康检查**：共享模块 `maas_runtime.health` 在容器内 `MAAS_HEALTH_PORT`（默认 **8001**）提供 `/healthz/live`、`/healthz/ready`；`model-ollama-worker` 复用 8000 `/health`，`model-inference-worker` 复用 8000 `/healthz/*`。镜像与 compose 均配 `healthcheck`（WS 型组件探 8001 `/healthz/live`、`model-inference-worker` 探 8000 `/healthz/live`）；`compose/runtime.yml` 使用 YAML 锚点统一配置。预置运行时镜像 tag 取 `MAAS_RELEASE_TAG`（当前 0.2.1）。

## 内置组件必装与自愈

- `deploy/images/components.yaml` 的 `required: true` 声明内置必装角色（当前：`model-ollama-worker`、`model-puller`、`dataset-importer`、`model-compressor`、`scanner`、`model-scanner`）。`node-agent` 为基础设施组件（随节点注册，不由组件目录管理）。
- 预置运行时：`compose/runtime.yml` 各运行时容器带 `maas.managed/maas.builtin/maas.role/maas.component_id=platform:<role>` label；node-agent 纳管后由 node-service 对账**注册为 `platform:<role>` 记录**（预置、名称即 role）。
- 仪表盘「预置运行时组件」**只显示 `platform:*` 预置组件**（名称=role，如 `model-puller`）；按需部署组件（`model-puller-xxx`）与未部署占位**不在仪表盘**，转由「运行组件」页管理。
- `node-service` 的 `ComponentEnsureJob`（默认每 60s，`maas.node.components.ensure.enabled/interval-ms`）在**在线节点**缺失必装角色时自动补部署（复用 `presets()` 的资源/卷/env，幂等；`uninstalled` 视为缺失）。
- 运行时启动韧性：`model-puller` 的 `ensure_bucket` 改为后台带退避重试，**不再因瞬时依赖退出**；平台设置读取失败仅告警。

## 基模存储路径（语义化）

- 路径：`s3://<bucket>/<prefix>/tenant-<tid>/<repoId>/<revision>/`（如 `s3://maas-models/base-models/tenant-0/openbmb/MiniCPM-V-4.6-gguf/main/`），**用仓库 ID 自解释**（原为雪花数字 ID）。
- 历史数据迁移：`python3 deploy/scripts/migrate-base-model-paths.py [--dry-run]`（复制到新前缀→删旧→更新 `base_model.model_uri`）。

## 数据集存储路径（语义化）

- 路径：`s3://<bucket>/datasets/tenant-<tid>/<repoSlug>/v<version>/`，其中 `repoSlug` 优先取来源仓库 ID（如 `dair-ai/emotion`），否则取数据集名称（空格转 `-`）。原为雪花数字 ID。
- 历史数据迁移：`python3 deploy/scripts/migrate-dataset-paths.py [--dry-run]`（复制→删旧→更新 `dataset.storage_uri`；同名冲突追加 `-<id后6>`）。

## 制品存储路径（语义化）

- 路径：`s3://<bucket>/<prefix>/tenant-<tid>/<jobSlug>/`，`prefix ∈ {training, compress}`，`jobSlug` 取**任务名**（空格转 `-`，空则 `job-<id>`）。原为任务雪花数字 ID。
- 未注册制品/孤儿目录迁移：`python3 deploy/scripts/migrate-artifact-orphan-dirs.py [--dry-run]`（有任务名用任务名，否则 `job-<id>`）。
- 历史数据迁移：`python3 deploy/scripts/migrate-artifact-paths.py [--dry-run]`（映射 `training.training_job`/`compress.compression_job` 的任务名；复制→删旧→更新 `artifact.model_artifact.storage_uri`；同名冲突加 `-<id后6>`；同任务多制品共享目录一并更新）。

## 训练创建向导（ADR-0014，可选）

| 变量 | 默认 | 说明 |
|---|---|---|
| `MAAS_TRAINING_WIZARD_ENABLED` | `false` | 训练创建/编辑的**向导严格校验**开关：开启后校验变体可调度（42202）、验证/测试集就绪（42203）、输出名/路径（42204）、超参按配方 schema（42201）；关闭时仅接受与存储新字段、跳过新校验（旧请求零变化） |
| `MAAS_TRAINING_LEAKAGE_BLOCK` | `false` | 训练版本存在跨 split 文件/行泄漏时阻断训练创建（校验接口仍返回 warn/error 提示） |
| `MAAS_TRAINING_HYPERPARAMS_STRICT` | `true` | 超参未知键策略：`true` 拒绝未知超参（42201），`false` 忽略并告警（宽松） |

> 相关：超参 schema 见 `deploy/trainers/trainers.yaml` 的 `hyperparams` 与 `docs/protocol/runtime/trainer-manifest.schema.json`。

## 训练执行模型与运行时镜像（问题①②）

| 变量 | 默认 | 说明 |
|---|---|---|
| `MAAS_TRAINING_CONTAINERIZED` | `true` | 训练执行模型：`true`=容器化一次性作业（node-service 创建容器，GPU 隔离/多机需要）；`false`=运行时工作器（training `/ws/training` 下发常驻 `model-trainer`，无需每作业拉镜像） |
| `TRAINER_IMAGE` | `registry.example.com:15000/maas/model-trainer:gpu-0.2.8@sha256:7596e589b5a73fec1d55ec13c9225a914bc0e444544f851f001ee135818d4cb9` | CPU trainer 镜像（通用运行时，按「厂商-版本」tag；节点侧补 `MAAS_REGISTRY_HOST` 前缀拉取） |
| `TRAINER_GPU_IMAGE` | `registry.example.com:15000/maas/model-trainer:gpu-0.2.8@sha256:7596e589b5a73fec1d55ec13c9225a914bc0e444544f851f001ee135818d4cb9` | AMD/ROCm trainer 镜像（通用运行时，tag=厂商-版本） |

- **镜像交付**：`bash deploy/scripts/build-components.sh --role model-trainer --tag <tag> [--base-vendor cpu|amd|huawei|intel] --registry <host:port> --push` → 产物 tag=`<vendor>-<tag>`（如 `cpu-0.2.3`/`amd-0.2.3`/`huawei-0.2.3`）；节点拉取；离线用 `prepare-offline.sh`（已含各厂商 `vendor-version` tag）。
- **registry 限定**：训练作业与引擎部署统一对 `maas/`、`public/` 前缀镜像补 `${MAAS_REGISTRY_HOST}/`（`com.maas.node.app.support.ImageRefResolver`）。
- **前置校验**：无在线计算节点 → `42205`（`TRAINING_NO_ONLINE_NODE`）。
- **短期解封**：镜像/registry 未就绪时，临时 `MAAS_TRAINING_CONTAINERIZED=false` 走工作器立即恢复训练。
- 方案详见 `docs/plan/training/training-execution-and-images-plan.md`。

## 训练镜像架构回退（2026-10-13）
| 变量 | 默认 | 说明 |
|---|---|---|
| `MAAS_TRAINING_ARCH_FALLBACK` | `off` | `off` / `arm64-amd64`：arm64 节点允许回退 amd64 运行时镜像（qemu 用户态模拟）；**默认关**。开启前提：节点已注册 qemu/binfmt，且接受性能/兼容风险。|

| `MAAS_AGENT_JOB_RECONCILE` | `true` | node-agent 回收孤儿作业容器（对照控制面 active-ids） |
| `MAAS_AGENT_JOB_RECONCILE_INTERVAL` | `60` | 孤儿对账间隔秒 |

## 镜像扫描器资源上限（2026-10-17）

| 变量 | 默认 | 说明 |
|---|---|---|
| `MAAS_SCANNER_CPUS` | `2` | 扫描容器 CPU 上限（cgroup） |
| `MAAS_SCANNER_MEMORY` | `4g` | 扫描容器内存上限 |
| `MAAS_SCANNER_MAX_CONCURRENCY` | `1` | 每节点并发扫描任务数 |
| `MAAS_SCANNER_VARIANT_CONCURRENCY` | `1` | 单任务内多变体并行数 |
| `MAAS_SCANNER_GOMAXPROCS` | `2` | cdxgen/Go 工具线程上限 |

> 背景：全量扫描（3 万+ 组件、763s）与训练任务并发时，曾导致宿主 `99.9% sy`、load >1000、swap 打满。扫描与训练建议错峰；CPU 训练可另设 `MAAS_TORCH_THREADS`（见训练镜像 env）。

## 训练暂停/冻结（2026-10-17）

| 变量 | 默认 | 说明 |
|---|---|---|
| `MAAS_TRAINING_FREEZE_TTL_SECONDS` | `600` | 冻结超过该秒数自动「保存并释放资源」（转 checkpoint） |
| `MAAS_TRAINING_FREEZE_TTL_SCAN_MS` | `60000` | 冻结回收扫描周期 |

## 训练检查点失效清理（2026-10-17）

| 变量 | 默认 | 说明 |
|---|---|---|
| `MAAS_TRAINING_CHECKPOINT_STALE_CLEANUP_ENABLED` | `true` | 是否启用 stale 检查点记录 TTL 清理 |
| `MAAS_TRAINING_CHECKPOINT_STALE_RETENTION_DAYS` | `7` | stale 记录保留天数；0/负数关闭 |
| `MAAS_TRAINING_CHECKPOINT_STALE_CLEANUP_INITIAL_DELAY_MS` | `300000` | 首启延迟 |
| `MAAS_TRAINING_CHECKPOINT_STALE_CLEANUP_INTERVAL_MS` | `86400000` | 清理周期 |

## GPU 训练/压缩租约（2026-10-29）

| 变量 | 默认 | 说明 |
|---|---|---|
| `MAAS_TRAINER_GPU_LEASE_ENABLED` | `true` | trainer GPU 租约开关 |
| `MAAS_TRAINER_GPU_BASE_MB` | `512` | trainer 基础 CUDA context 租约 |
| `MAAS_TRAINER_GPU_PER_CARD_MB` | `0` | 单卡训练预算；0=总显存减 1GiB |
| `MAAS_COMPRESSOR_GPU_LEASE_ENABLED` | `true` | compressor GPU 租约开关 |
| `MAAS_COMPRESSOR_GPU_MODEL_MB` | `8192` | 单个压缩任务预算 |
| `MAAS_TRAINER_QOS_ENABLED` | `true` | 训练启动前等待交互 demand 清空并登记 BATCH demand |
| `MAAS_COMPRESSOR_QOS_ENABLED` | `true` | GPU 压缩启动前等待交互 demand 清空并登记 BATCH demand |
| `MAAS_COMPRESSOR_BACKENDS` | `gptq,awq,prune` | 压缩 worker 可承接方法（逗号分隔）；GGUF worker 固定 `gguf` |
| `MAAS_QOS_URI` | `http://maas-gateway:8080` | 训练/压缩 GPU QoS 内部地址 |
| `MAAS_QOS_ADMISSION_MAX_WAIT_S` | `300` | BATCH 启动等待交互 demand 的上限（秒） |
| `MAAS_QOS_PRIORITY` | `40` | 训练/压缩 BATCH 优先级 |
| `MAAS_QOS_TTL_S` | `600` | BATCH demand TTL（秒） |
| `MAAS_QOS_HEARTBEAT_S` | `60` | BATCH demand 心跳周期（秒） |
| `MAAS_TRAINER_QOS_PREEMPT_ENABLED` | `false` | 交互 demand 持续时允许训练 checkpoint 抢占（opt-in） |
| `MAAS_QOS_PREEMPT_MIN_DEMAND_S` | `15` | 交互 demand 持续多少秒才触发训练抢占 |
| `MAAS_GPU_GOVERNOR_URI` | `http://maas-gateway:8080` | Governor 内部地址 |
| `MAAS_GPU_LEASE_TTL_S` / `HEARTBEAT_S` | `600` / `60` | 任务租约 TTL / 续租周期 |

## GPU 推理租约（2026-10-29）

| 变量 | 默认 | 说明 |
|---|---|---|
| `MAAS_INFER_GPU_LEASE_ENABLED` | `true` | inference-worker GPU 租约开关（CPU/dry-run 自动跳过） |
| `MAAS_OLLAMA_WORKER_GPU_LEASE_ENABLED` | `true` | model-ollama-worker/Ollama GPU 租约开关 |
| `MAAS_GPU_GOVERNOR_URI` | `http://maas-gateway:8080` | GPU Governor 内部地址 |
| `MAAS_GPU_LEASE_TTL_S` | `600` | 推理租约 TTL（秒） |
| `MAAS_GPU_LEASE_HEARTBEAT_S` | `60` | 推理租约续租周期（秒） |
| `MAAS_INFER_GPU_BASE_MB` | `512` | inference-worker 基础 CUDA context 租约 |
| `MAAS_INFER_GPU_DEFAULT_MB` | `8192` | 无法计算显存比例时的推理模型预算 |
| `MAAS_GPU_QOS_ENABLED` | `true` | inference/chat 请求登记交互 demand（CPU/dry-run 自动跳过模型加载 demand） |
| `MAAS_GPU_QOS_URI` | `http://maas-gateway:8080` | GPU QoS 内部地址；分离部署指向管理面网关 |
| `MAAS_GPU_QOS_TTL_S` | `90` | inference 请求 demand TTL（秒） |
| `MAAS_GPU_QOS_HEARTBEAT_S` | `15` | inference demand 心跳周期（秒） |
| `MAAS_GPU_QOS_PRIORITY` | `10` | inference/chat 交互优先级 |
| `MAAS_GPU_QOS_DEADLINE_MS` | `30000` | inference 请求业务 deadline（毫秒） |
| `MAAS_OLLAMA_WORKER_GPU_BASE_MB` | `512` | model-ollama-worker/Ollama 基础租约 |
| `MAAS_OLLAMA_WORKER_GPU_MODEL_MB` | `8192` | 单 Ollama endpoint 模型预算 |

## 训练实时指标持久化（2026-10-17）

| 变量 | 默认 | 说明 |
|---|---|---|
| `MAAS_TRAINING_RUNTIME_METRICS_TTL_SECONDS` | `604800` | Redis 中训练指标点/最新元数据 TTL（默认 7 天）；Redis 不可用时自动降级内存 |

## Python 运行时内存基线（2026-10-26）

| 服务 | mem_limit | 说明 |
|---|---:|---|
| imagegen-worker | 32G | Qwen 模型常驻；`IMAGEGEN_IDLE_TTL_S=180`，专用卡可设 `0` |
| speech-asr-worker | 6G | `SPEECH_ASR_IDLE_UNLOAD_SECONDS=900` |
| speech-tts-worker | 3G | `SPEECH_TTS_IDLE_UNLOAD_SECONDS=900` |
| translation-service | 6G | 翻译模型/引擎运行时 |
| model-puller | 2G | 下载任务型 |
| model-ollama-worker | 2G | 控制桥 + 大模型流式下载缓存；Ollama 模型由 Ollama 管理，停止 endpoint 时显式卸载；`model-server` 为兼容别名 |
| node-agent | 512M | 节点控制面 |
| dataset-importer/scanner/transformer/indexer | 各 1G | 数据任务控制面 |
| model-scanner | 8G | 扫描子进程受 rlimit/超时约束 |
| model-compressor/model-trainer | 不设小上限 | 批处理子进程需要按任务压测后定档；compressor 已加 sourceBytes 内存预检与低内存加载 |

- `imagegen-worker` 的 `file` 页缓存不是 Python anon 泄漏；不要用 `drop_caches` 代替回收。
- 基线校验：`bash deploy/scripts/check-python-memory.sh`。
- `model-compressor`/`model-trainer` 的 cgroup 上限需结合真实批任务峰值单独评估。

## Java 微服务内存基线（2026-10-23）

所有 Java 服务统一注入：

```text
JAVA_TOOL_OPTIONS=-XX:InitialRAMPercentage=5 -XX:MaxRAMPercentage=50 -XX:MaxHeapFreeRatio=40 -XX:MinHeapFreeRatio=10 -XX:+UseG1GC -XX:MaxGCPauseMillis=200 -XX:G1PeriodicGCInterval=300000 -XX:+G1PeriodicGCInvokesConcurrent -XX:+ExitOnOutOfMemoryError
MANAGEMENT_ENDPOINTS_WEB_EXPOSURE_INCLUDE=health,info,prometheus
```

容器分档（基础 Compose / `docker-compose.resource-governance.yml` / Helm）：

| 档位 | 服务 | mem_limit | 堆上限约 | 备注 |
|---|---|---:|---:|---|
| image | image-service | 4G | 2G | 构建/GC 高峰 |
| serving | serving-service | 5G | 3G | 实际 RSS 约 3.5G，不能降到 3G |
| heavy | model-service | 3G | 1.8G | `MaxRAMPercentage=60` |
| heavy | node-service | 3G | 1.5G | 默认 50% |
| orchestration | training/dataset | 4G | 2.4G | `MaxRAMPercentage=60` |
| medium | gateway/admin/artifact/compress/scheduler | 2G | 1G | 默认 |
| light | assistant/eval/file/chat/speech | 1G | 512M | 小容器保留非堆余量 |

- `memswap_limit = mem_limit`，禁止这些服务继续消耗宿主 swap。
- 3G/4G/5G 重服务使用 `MaxRAMPercentage=60`；1G/2G 服务保持 50%，避免非堆空间不足。
- Hikari 全局 `6/2`，image-service `8`；连接预算约从 131 降到 52。
- `/actuator/prometheus` 仅在集群内暴露，由 `deploy/monitoring` 抓取。
- 若调整 `mem_limit`，JVM 堆会按 `MaxRAMPercentage` 自动变化，无需单独改 `-Xmx`。
- 基线校验：`bash deploy/scripts/check-java-memory.sh`。
- G1 周期回收只能降低部分 RSS，不能保证回到初始值。

## 翻译应用（profile=translation）

| 变量 | 默认 | 说明 |
|---|---|---|
| `TRANSLATION_MODEL_DIR` | `../docker_data/translation` | 翻译模型卷；包含 `manifest.json`、术语表、反馈文件与 Argos 包数据 |
| `TRANSLATION_WORKER_URL` | `http://translation-worker:8010` | translation-service 调用的 worker 内部地址；留空则退回进程内模式 |
| `TRANSLATION_WORKER_TIMEOUT_SECONDS` | `120` | service 调 worker 的单次超时；首次 Argos/MiniSBD 加载可能较慢 |
| `TRANSLATION_LLM_BASE_URL` | `http://translation-llm-worker:8000/v1` | service 直连专用 LLM worker |
| `TRANSLATION_LLM_CACHE_DIR` | `/data/models` | 与 inference-worker 共享的本地 SSD 模型缓存 |
| `TRANSLATION_LLM_TELEMETRY_ENABLED` | `true` | 上报 idle/cache 事件与 worker 快照 |
| `TRANSLATION_LLM_STATS_INTERVAL_S` | `60` | worker 快照上报周期（秒） |
| `TRANSLATION_LLM_CACHE_MAX_BYTES` | `214748364800` | 缓存容量上限 |
| `TRANSLATION_LLM_CACHE_BASE_TTL_DAYS` | `30` | 基模缓存 TTL |
| `TRANSLATION_LLM_CACHE_ADAPTER_TTL_DAYS` | `7` | 适配器缓存 TTL |
| `TRANSLATION_LLM_CACHE_HIGH_WATERMARK` | `85` | 缓存高水位 |
| `TRANSLATION_LLM_CACHE_LOW_WATERMARK` | `75` | 缓存低水位 |
| `TRANSLATION_LLM_CACHE_GC_INTERVAL_S` | `21600` | 缓存 GC 周期（秒） |
| `TRANSLATION_LLM_CACHE_GC_ENABLED` | `true` | 是否启用缓存 GC |
| `TRANSLATION_SERVICE_IMAGE` | `registry.example.com:15000/maas/translation-service:0.1.15@sha256:6a7766459786e24e6563cc2ae76483e1c42768a55888723c375f6f6b0c3ffe52` | 翻译服务镜像（异步 job/Redis） |
| `TRANSLATION_LLM_IMAGE` | `registry.example.com:15000/maas/translation-llm-worker:0.1.2@sha256:71179b9141b4e3e802c76e4c01170066f0f1140ac8559c107fed5040dde71710` | 专用 LLM worker 镜像 |
| `TRANSLATION_REDIS_URL` | `redis://redis:6379/0` | 异步翻译 job 状态存储 |
| `TRANSLATION_JOB_TTL_SECONDS` | `86400` | 异步翻译 job 保留秒数 |
| `TRANSLATION_JOB_GPU_DEADLINE_SECONDS` | `30` | 异步 job 等待 LLM/GPU 的严格上限；超时切非 LLM CPU |
| `TRANSLATION_JOB_CPU_FALLBACK_ENABLED` | `true` | 是否启用严格 30s CPU fallback |
| `TRANSLATION_LLM_QOS_ENABLED` | `true` | 翻译请求登记交互 demand，提示 imagegen 让出计算 |
| `TRANSLATION_LLM_QOS_TTL_S` | `90` | 交互 demand TTL（秒），请求期间心跳续期 |
| `TRANSLATION_LLM_QOS_HEARTBEAT_S` | `15` | 交互 demand 心跳周期（秒） |
| `TRANSLATION_LLM_BASE_IMAGE` | inference-worker vLLM 基础镜像 | 复用底座，不复用端点/模型 |
| `TRANSLATION_LLM_MAX_LOADED_MODELS` | `2` | 同时加载模型数上限 |
| `TRANSLATION_LLM_1_8B_VRAM_BUDGET_MIB` | `12288` | 1.8B 显存预算（MiB），加载时按 GPU 总量换算 |
| `TRANSLATION_LLM_1_8B_IDLE_TTL_S` | `300` | 1.8B 空闲卸载秒数 |
| `TRANSLATION_LLM_7B_VRAM_BUDGET_MIB` | `24576` | 7B 显存预算（MiB），加载时按 GPU 总量换算 |
| `TRANSLATION_LLM_7B_IDLE_TTL_S` | `120` | 7B 空闲卸载秒数 |
| `TRANSLATION_LLM_GPU_LEASE_ENABLED` | `true` | 模型驻留申请 RESIDENCY 租约；关闭会导致显存未纳管 |
| `TRANSLATION_LLM_GPU_GOVERNOR_URI` | `http://maas-gateway:8080` | GPU Governor 地址 |
| `TRANSLATION_LLM_GPU_LEASE_MAX_WAIT_MS` | `300000` | 租约申请最长等待时间（毫秒） |
| `TRANSLATION_LLM_GPU_LEASE_POLL_MS` | `2000` | 租约轮询间隔（毫秒） |
| `TRANSLATION_LLM_GPU_LEASE_TTL_S` | `600` | 租约 TTL（秒） |
| `TRANSLATION_LLM_GPU_LEASE_HEARTBEAT_S` | `60` | 租约心跳间隔（秒） |
| `TRANSLATION_HOT_PAIRS` | `en->zh-CN,zh-CN->en` | 启动预热方向 |
| `TRANSLATION_OPUS_THREADS` | `4` | OPUS CPU 线程数 |
| `TRANSLATION_OPUS_BEAMS` | `1` | OPUS beam；1 为 greedy，低延迟 |
| `TRANSLATION_LLM_BASE_URL` | `http://translation-llm-worker:8000/v1` | service 直连专用 LLM worker；旧部署可覆盖 |
| `TRANSLATION_LLM_API_KEY` | 空 | LLM-MT API Key，部署时注入 |
| `TRANSLATION_DEFAULT_MODE` | `auto` | 默认翻译模式：auto/fast/standard/high；auto 优先 standard，否则 fast |
| `TRANSLATION_HOT_MODES` | `standard` | 预热模式；多个用逗号分隔 |

## 数据集许可

- `MAAS_DATASET_ASSET_LICENSE_ALLOW_NONCOMMERCIAL`：内部训练允许 NC 许可（默认 `false`，仅降级为 warn）。
- `MAAS_DATASET_ASSET_LICENSE_BLOCK_UNKNOWN`：未知许可是否阻断（默认 `false`，即 warn）。

## 推理预热

- `MAAS_SERVING_WARMUP_ENABLED`：就绪后主动预热（默认 `true`）。
- `MAAS_SERVING_WARMUP_TIMEOUT_SECONDS`：预热超时（默认 `120`）。

## 流水线可选能力

- `MAAS_PIPELINE_EXECUTOR_ENABLED`：运行执行器（默认 `true`）。
- `MAAS_PIPELINE_EXECUTOR_MAX_CONCURRENT`：单副本并发执行数（默认 `1`，最大 `32`）。
- `MAAS_PIPELINE_APPROVAL_ENABLED`：自动审批（默认 `false`，开源版开箱即用不阻断）。
- `MAAS_PIPELINE_APPROVAL_TIMEOUT_HOURS`：审批超时提醒小时数。

## 流水线成本策略

- `MAAS_PIPELINE_GPU_HOURLY_CNY`：GPU 小时单价（默认 `0`）。
- `MAAS_PIPELINE_TOKEN_PER_1K_CNY`：每千 completion token 单价。
- `MAAS_PIPELINE_STORAGE_GB_MONTH_CNY`：存储 GB/月单价。
- `MAAS_PIPELINE_EVAL_CNY`：单次评测成本。
- `MAAS_PIPELINE_STORAGE_RETENTION_DAYS`：存储摊销天数（默认 `30`）。
- `MAAS_PIPELINE_GPU_SHARE_FACTOR` / `MAAS_PIPELINE_STORAGE_SHARE_FACTOR`：分摊系数（默认 `1`）。
