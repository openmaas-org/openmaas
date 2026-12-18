[简体中文](./README.md) | [English](./README.en.md)

# E2E 冒烟（Playwright-core）

训练创建向导与相关接口的端到端冒烟脚本（不引入第三方 UI/测试框架，仅用 `playwright-core`）。

## 依赖
```bash
cd e2e
npm install                 # 安装 playwright-core
# 需要本地 chromium：任选其一
npx playwright install chromium
# 或复用已有：export CHROME_PATH=/path/to/chrome
# 或指定浏览器根：export PLAYWRIGHT_BROWSERS_PATH=~/.cache/ms-playwright
```

## 严格禁止

**不要在 maas-m0 日常项目上叠加 `docker-compose.e2e.yml`。**
该 overlay 会覆盖 PostgreSQL/MinIO/Nacos/Redis 数据卷。E2E 必须使用独立 project name 和独立环境：

```bash
docker compose -p maas-e2e -f docker-compose.yml -f docker-compose.e2e.yml up -d
```

## 前置（被测环境）
- Web（Vite dev）：`WEB_URL`，默认 `http://localhost:5173`
- 网关 API：`API_URL`，默认 `http://localhost:18080`
- 管理员账号：`MAAS_USER` / `MAAS_PASS`，默认 `admin/admin`

## 运行
```bash
node run.mjs                     # 全部
node run.mjs p2-draft p12-p3     # 指定（不带 .mjs）
```

## 国际化 E2E（tests/i18n.mjs）

验证：接口按 `Accept-Language` 本地化、菜单/模型体验/通知文案、CJK 泄漏扫描（代表性语种）。

```bash
cd e2e
MAAS_PASS=<admin 密码> node tests/i18n.mjs
# 可选：
# I18N_E2E_DB=0          跳过通知 DB fixture（不测铃铛通知）
# I18N_E2E_OUT=<path>    指定报告路径（默认 docs/test-reports/i18n-e2e-<date>.json）
# MAAS_USER=admin API_URL=http://localhost:18080 WEB_URL=http://localhost:5173
```

CI：`.github/workflows/i18n-e2e.yml`（手动触发，需要 Secret `MAAS_PASS` 与可访问的栈）。

## 性能基线（perf/，不建议每次冒烟执行）

```bash
MAAS_ADMIN_TOKEN=<token> PERF_SAMPLES=20 PERF_TTS_SAMPLES=5 PERF_WARMUP=2 \
PERF_OUT=docs/test-reports/chat-p95-2026-10-29.json \
node perf/chat-p95.mjs
```

## 脚本清单（tests/）
| 脚本 | 覆盖 |
|---|---|
| `p2-node` | 节点选项/加速器/运行计划/适配提示/摘要 |
| `p2-edit` | 编辑：预填、状态锁定、diff 保存与持久化 |
| `p2-draft` | 服务端草稿：保存/恢复/放弃、提交清空、只读查看/复制 |
| `p3-data` | 数据步：筛选、子集选择、提交后 `trainSubsetId` 落库 |
| `p4-ui` | 交互：跳转、重试相邻默认10、节点前置、平台/厂商、精度、摘要 |
| `p5-ui` | 取消/保存草稿、节点详情、基础镜像提示相邻 |
| `p6-draft` | 服务端草稿跨端恢复/放弃清空 |
| `p7-runtime` | 运行时镜像候选/可达、构建入口、摘要行 |
| `p8-build` | 构建提交与进度面板 |
| `p9-output` | 作业输出：预计输出预览 |
| `p10-p1` | 选项修正：模型/数据集格式来源、未标注 |
| `p11-p2` | 模型步：筛选、标签、变体说明、大小滑尺 |
| `p12-p3` | 任务类型两级分类（optgroup + 大类过滤） |
| `p13-p4` | 采样作用域 train/val/test + 血缘（configJson） |
| `p15-range` | 范围滑尺（单轨道双滑块，显示当前值） |
| `p16-slider2` | 滑尺增强：刻度/键盘/重置 |
| `p19` | 数据准备按集分块（数据集+采样同色块） |
| `p20` | 采样物化主开关 + 三集子开关 |
| `p21` | 采样/物化样式与语义（字号/语义色/图标） |
| `p22-ratio` | 采样比例 ÷10/×10 与预估样本数、物化说明/气泡 |
| `p23-reorg` | 步骤重排（容器镜像步）、编排移入精度/检查点、资源顺序与联动 |
| `p24-validate` | 校验对话框：流式浅层/深层校验、重校验、复制、关闭 |
| `training-detail-ui` | 训练详情：吸顶摘要、锚点、键盘翻页、检查点文件弹窗 |
| `training-metrics-chart` | 指标图：loss/lr 双轴、EMA 开关、tooltip、最新值+趋势、>2k 降采样 |
| `training-artifact-files` | 产物卡：文件/文件夹、路径行、名称左对齐、时间/大小、文件预览对话框 |
| `app-startup-resilience` | 首屏：登录校验接口卡住时超时放行，不永久转圈 |
| `training-control-gating` | 训练控制：按配方能力显隐按钮、暂停方式选择、无能力提示 |
| `trainer-control-matrix` | 控制矩阵：30 个配方能力字段完整、训练类无缺口、L3/custom 校验 |
| `training-list-control-gating` | 训练列表：行操作与批量动作按配方控制能力过滤 |
| `training-checkpoint-state-ui` | 检查点状态：完整/仅权重、体积汇总、存储告警、saveOptimizer 开关 |
| `compress-canvas-p1` | 压缩画布：条件边/失败分支、布局恢复、REGISTER/GATE 表单、模板实例化、校验并运行入口；支持 `MAAS_ADMIN_TOKEN` |
| `artifact-governance-p0a` | 制品治理面板、快速评测深链、补全模型卡入口 |
| `artifact-publication` | 公开通道提示、公开卡草稿、版本 diff/回滚、公开预检、提交审批、HF 导出、发布与审计 |
| `compress-plan-p0` | 压缩计划动作矩阵、向导→画布、快速压缩→向导单向升级 |
| `compress-plans-list` | 方案列表快速视图、归档/恢复、批量删除草稿、通知铃铛 |
| `storage-governance` | 存储看板、孤儿前缀扫描、清理候选 dry-run、清理请求取消 |
| `navigation-ia` | 菜单分组顺序、GPU 治理单入口、旧 GPU 路由重定向 |
| `compress-plans-list` | 方案列表快速视图、归档/恢复、批量删除草稿、通知铃铛 |
| `storage-governance` | 存储看板、孤儿前缀扫描、清理候选 dry-run、清理请求取消 |
| `navigation-ia` | 菜单分组顺序、GPU 治理单入口、旧 GPU 路由重定向 |
| `compress-logs-compare` | 步骤日志对话框、压缩任务多选对比与可比性提示 |
| `compress-template-p2` | 模板历史/对比/回滚、移动端无横向溢出 |
| `inference-ui` | 推理 UI：详情 Tab/深链、统计、版本历史、移动端卡片、真流式对话、Markdown、导出、清空 |
| `chat-isolation` | 元境租户+用户隔离：会话/消息/SSE/真人 peer/私有 TTS 越权；需 `MAAS_ADMIN_TOKEN` 或可用管理员账号 |
| `chat-isolation-ui` | 元境 UI 级用户隔离：A 的机器人会话仅 A 可见；A-B 真人会话仅双方可见 |
| `perf/compress-canvas-dag` | 压缩画布大 DAG 基线：`DAG_NODES`（默认 50）首屏/全量渲染/拖拽耗时 |
| `perf/chat-p95` | 元境文本/TTS p95 基线；不在默认冒烟中执行；支持 `PERF_SAMPLES`、`PERF_TTS_SAMPLES`、`PERF_WARMUP`、`PERF_OUT` |
| `perf/chat-media-p95` | chat-specific ASR / 图片 p95 采样；支持 `ASR_SAMPLES`、`IMAGE_SAMPLES`、`PERF_OUT`；图片需要足够 GPU 显存 |
