# maas-translation-llm-worker

专用翻译 LLM worker：OpenAI 兼容 HTTP、独立模型缓存/端点、按需加载与空闲卸载。

## 接口

```text
POST /v1/chat/completions
GET  /v1/models
GET  /healthz/live
GET  /healthz/ready
GET  /admin/state
POST /admin/unload
```

## 配置

```text
TRANSLATION_LLM_WORKER_PORT=8000
TRANSLATION_LLM_CACHE_DIR=/data/models
TRANSLATION_LLM_MAX_LOADED_MODELS=2
TRANSLATION_LLM_1_8B_VRAM_BUDGET_MIB=12288
TRANSLATION_LLM_1_8B_IDLE_TTL_S=300
TRANSLATION_LLM_7B_VRAM_BUDGET_MIB=24576
TRANSLATION_LLM_7B_IDLE_TTL_S=120
TRANSLATION_LLM_GPU_LEASE_ENABLED=true
TRANSLATION_LLM_GPU_GOVERNOR_URI=http://maas-gateway:8080
TRANSLATION_LLM_GPU_LEASE_MAX_WAIT_MS=300000
TRANSLATION_LLM_GPU_LEASE_POLL_MS=2000
TRANSLATION_LLM_GPU_LEASE_TTL_S=600
TRANSLATION_LLM_GPU_LEASE_HEARTBEAT_S=60
```

- 首次请求懒加载模型；
- 1.8B 空闲 300s、7B 空闲 120s 且无在途请求时卸载；
- 加载前查询 GPU 总量/空闲量，把 MiB 预算换算为 vLLM 比例；
- 显存不足时按 LRU 驱逐空闲模型；7B 可驱逐 1.8B；
- 模型文件复用 inference-worker 的本地 SSD 缓存 `/data/models`；
- 默认启用 GPU Lease，模型驻留持有 RESIDENCY_LEASE，卸载时释放；
- `enforce_eager=true` 避免首次请求触发长 torch.compile。

## 独立边界

- 不复用通用 inference-worker 的端点/模型实例/显存生命周期；
- 复用 inference-worker 的 vLLM/ROCm 基础镜像与本地 SSD 模型文件缓存；
- 1.8B/7B 分别按需加载、独立 TTL、独立显存预算；
- translation-service 直接调用本服务，不经过 translation-worker。
