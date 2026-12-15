# 端口映射表

> 规则：宿主机暴露端口统一为「原端口 + 10000」；Java 业务服务不对宿主机暴露。
> 说明：数据库为 **PostgreSQL**（非 MySQL），且**未引入 RabbitMQ**（消息编排走 WebSocket）。

## 管理面（management）

| 服务 | 容器端口 | 宿主机端口 | 协议 | 暴露范围 | 备注 |
|---|---|---|---|---|---|
| maas-gateway | 8080 | 18080 | HTTP/WS | 宿主机 | 统一入口（REST + `/ws/**`）；原端口 8080 |
| nacos | 8848 | 18848 | HTTP | 宿主机 | 控制台/OpenAPI |
| nacos | 9848 | 19849 | gRPC | 宿主机 | 供客户端 gRPC（生产可仅内网） |
| postgres | 5432 | 15432 | TCP | 宿主机 | 每服务独立库；生产可不映射 |
| redis | 6379 | 16379 | TCP | 宿主机 | 限流缓存 |
| minio (S3 API) | 9000 | 19000 | HTTP | 宿主机 | 运行时跨主机访问此端口 |
| minio (Console) | 9001 | 19001 | HTTP | 宿主机 | 浏览器控制台 |
| base-model-service | 8081 | — | HTTP/WS | 集群内网 | 经网关统一入口 |
| dataset-service | 8082 | — | HTTP/WS | 集群内网 | 经网关统一入口 |
| training-orchestration | 8083 | — | HTTP/WS | 集群内网 | 经网关统一入口 |
| artifact-service | 8084 | — | HTTP | 集群内网 | 经网关统一入口 |
| file-service | 8094 | 18094 | HTTP | 宿主机（前端直连） | 文件内容服务：压缩包/Parquet/预览/导出清单（不经网关） |
| serving-service | 8085 | — | HTTP/WS | 集群内网 | 经网关统一入口 |
| eval-service | 8086 | — | HTTP | 集群内网 | 经网关统一入口 |
| compress-service | 8087 | — | HTTP/WS | 集群内网 | 经网关统一入口 |

## 运行时（runtime）

| 服务 | 容器端口 | 宿主机端口 | 协议 | 暴露范围 | 备注 |
|---|---|---|---|---|---|
| model-ollama-worker | 8000 | 18000 | HTTP | 宿主机 | Ollama OpenAI/SSE 端点（原 model-server） |
| model-inference-worker | 8000 | 18010 | HTTP | 宿主机 | vLLM ROCm OpenAI 兼容端点；对外端口由 `INFER_HTTP_PORT` 控制 |
| ollama | 11434 | — | HTTP | 运行时内网 | 仅由 model-ollama-worker 调用 |
| model-puller | — | — | WS(出站) | — | **不监听端口**（WS 客户端） |
| model-trainer | — | — | WS(出站) | — | 同上 |
| model-compressor | — | — | WS(出站) | — | 同上 |
| dataset-importer | — | — | WS(出站) | — | 同上 |

## 单机聚合入口（根 `docker-compose.yml`）

| 服务 | 容器端口 | 宿主机端口 | 备注 |
|---|---|---|---|
| maas-web | 5173 | 5173 | **仅单机开发用**（Vite dev server），不在 +10000 端口体系内；生产建议由 Nginx 托管构建产物 |

## 跨主机依赖（分离模式）

运行时是 WS 出站客户端，仅需可达管理面以下端口：

| 目标 | 地址 | 用途 |
|---|---|---|
| maas-gateway | `ws://<MANAGEMENT_HOST>:18080/ws/{runtime,training,serving,compress,dataset}` | 控制面（任务下发/进度/结果） |
| minio | `<MANAGEMENT_HOST>:19000` | 对象存储（模型/数据集/制品读写） |

> 运行时不连接 Nacos/Redis/PostgreSQL。
