# 监控与告警（镜像模块 P7.4 + 节点/组件）

- `node-service` 在内部端点 `GET /internal/nodes/metrics` 导出指标：
  - `nodes_total`、`node_status_count{status}`、`nodes_online`
  - `components_total`、`component_status_count{status}`、`component_up{component_id,node_id,role}`
  - `component_action_total{action}`、`component_exec_total{result}`
- `image-service` 在内部端点 `GET /internal/images/metrics` 导出 Prometheus 文本指标（无额外依赖）：
  - `image_pull_tasks{status}`、`image_pull_total{result}`（成功/失败/取消）
  - `image_build_tasks{status}`、`image_build_total{result}`
  - `image_scan_total{result=scanned|flagged|failed}`
  - `image_builders_online`、`image_disk_free_bytes`、`image_disk_used_percent`
- 启动监控栈：`docker compose -f deploy/monitoring/docker-compose.monitoring.yml up -d`（Prometheus http://localhost:19090）。
- 告警规则见 `alerts.yml`：镜像（队列积压、拉取/构建失败率、构建器离线、磁盘高水位、扫描 flagged）与节点（`NodeOffline` 无在线节点、`ComponentFailed` 组件失败、`ComponentRestartStorm` 频繁重启、`ContainerExecFailure` exec 失败增多）。
- `image-service` 指标端点为内部网络接口，请仅允许监控网段访问。
- **通知渠道**：应用侧 `MAAS_IMAGE_NOTIFY_WEBHOOK`（拉取完成/失败）；告警邮件/Webhook 由 Alertmanager 负责。`docker-compose.monitoring.yml` 通过 `alertmanager-entrypoint.sh` 注入 `SMTP_HOST/SMTP_FROM/SMTP_USER/SMTP_PASSWORD/ALERT_EMAIL_TO/ALERT_WEBHOOK_URL`，未配置时使用占位值。
- 启动后：Prometheus http://localhost:19090，Alertmanager http://localhost:19093，Grafana http://localhost:13000（admin/admin，预置「AI-MaaS Image Service」「AI-MaaS Node Service」面板）。

## Java 服务 JVM / Hikari 监控（2026-10-23）

- 所有 Java 服务通过 Micrometer 暴露 `GET /actuator/prometheus`（仅集群内）。
- Prometheus 任务 `maas-java` 抓取 14 个服务；任务 `cadvisor` 采集容器 RSS/limit。
- 关键指标：
  - `jvm_memory_used_bytes{area="heap"}` / `jvm_memory_max_bytes{area="heap"}`
  - `jvm_gc_pause_seconds`
  - `process_resident_memory_bytes`
  - `hikaricp_connections_active|idle|pending|timeout_total`
  - `up{job="maas-java"}`
- 告警组 `java-runtime`：服务 down、堆 >85%、GC 时间占比 >10%、RSS >85% limit、未设置内存上限、Hikari pending/timeout。
- 告警组 `worker-runtime`：ImageGen 空闲模型驻留、Python/worker RSS >85% limit、容器 OOM。
- 告警组 `translation-runtime`：翻译服务/1.8B endpoint 不可达、请求错误率、P95 延迟、排队和 fallback。
- Grafana 面板 `translation-runtime.json`：请求/延迟/排队/降级/1.8B endpoint 状态。
- 抓取任务 `translation-service`（`:8010/metrics`）与 `translation-1.8b`（`:8000/metrics`）。
- ImageGen worker 的 `/metrics` 需接入 Prometheus 目标后，`ImageGenModelIdleResident` 才会生效。
- Grafana 面板：`AI-MaaS Java Runtime`（`jvm-services.json`）。
- 启动：`docker compose -f deploy/monitoring/docker-compose.monitoring.yml up -d`。

## Speech App Plane（可选）

- `apps.sh enable speech` 会把 `targets/apps/speech.json.example` 复制为 `speech.json`；Prometheus `file_sd` 自动加载。
- `apps.sh disable speech` 删除 target 文件，避免 App 关闭后长期 `up=0` 告警。
- 告警组 `speech-runtime`：`SpeechServiceDown`、`SpeechWorkerRssHigh`。
- JVM 面板的 Service Up 已包含 `speech-app`。
