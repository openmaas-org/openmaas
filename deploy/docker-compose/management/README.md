# 管理面（management）

中间件（Nacos / PostgreSQL / Redis / Silo（MinIO 兼容对象存储））+ 7 个 Java 业务服务 + `maas-gateway`。
定义位于 `../compose/management.yml`，本入口通过 `include` 复用。

## 端口（宿主机 = 容器端口 + 10000）

| 服务 | 宿主机端口 |
|---|---|
| maas-gateway | 18080 |
| nacos | 18848 / 19849 |
| postgres | 15432 |
| redis | 16379 |
| minio | 19000 (Silo S3) / 19001 (Silo Console) |

Java 业务服务（8081-8087）仅内网，不暴露。

## 启动

```bash
cp .env.example .env      # 按需修改口令
docker compose up -d --build
curl http://localhost:18080/actuator/health
```

或使用脚本：`bash ../scripts/deploy-management.sh`。

## 跨主机（分离模式）

算力节点上的运行时需可达本节点的 **18080**（网关 WS）与 **19000**（Silo S3，MinIO 兼容）。
`SERVING_ADVERTISE_HOST` 应设为算力节点 IP，使推理 `endpointUrl` 对管理面可达。
