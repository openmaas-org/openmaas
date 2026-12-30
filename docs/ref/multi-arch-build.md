[简体中文](./multi-arch-build.md) | [English](./multi-arch-build.en.md)

# 多架构镜像构建（节点组件）

> 解决：ARM64 等非 amd64 计算节点无法更新 node-agent / 运行节点组件的问题。
> 原则：所有**部署到管理面之外节点**的组件均以 **registry manifest list（多架构）** 发布；节点按自身架构自动拉取。

## 一、主流 CPU 架构清单

| 级别 | 平台 | 说明 |
|---|---|---|
| Tier1（默认） | `linux/amd64`、`linux/arm64/v8` | 覆盖 x86_64 与 aarch64 服务器 |
| Tier2（可选） | `linux/arm/v7`、`linux/ppc64le`、`linux/s390x` | 通过 `MAAS_PLATFORMS` 扩展 |
| Tier3（实验） | `linux/riscv64`、`linux/386`、`linux/mips64le` | 按需 |

> GPU 引擎（CUDA/ROCm，如 vLLM/ROCm 基础镜像）上游多为 **amd64**；CPU 类组件与基础镜像做多架构。

## 二、节点侧组件清单（均需多架构）

| 角色 | 目录 | 默认架构 |
|---|---|---|
| `node-agent` | `runtimes/node-agent` | amd64 + arm64 |
| `model-puller` | `runtimes/model-puller` | amd64 + arm64 |
| `dataset-importer` | `runtimes/dataset-importer` | amd64 + arm64 |
| `model-trainer` | `runtimes/model-trainer` | CPU 多架构；GPU 依基础镜像 |
| `model-ollama-worker` | `runtimes/model-ollama-worker` | CPU 多架构；GPU 只给 Ollama 引擎 |
| `inference-worker` | `runtimes/inference-worker` | CPU 多架构；GPU 依基础镜像 |
| `model-compressor` | `runtimes/model-compressor` | CPU 多架构；ROCm `cap`/`gguf-cap` 变体 amd64 例外 |
| `image-builder` | `runtimes/image-builder` | amd64 + arm64 |

## 三、构建方式

### 一键（推荐）
```bash
# 默认 amd64+arm64，构建基础镜像 + 全部组件并推送 registry
REGISTRY=registry.example.com:15000 bash deploy/scripts/build-multiarch.sh
# 自定义平台与标签
REGISTRY=registry.example.com:15000 bash deploy/scripts/build-multiarch.sh \
  --platform linux/amd64,linux/arm64 --tag 0.4.8 --vendor cpu
```

### 分步
```bash
# 1) 基础镜像（CPU 多架构；GPU 依 vendor）
bash deploy/scripts/build-base.sh --vendor cpu --platform linux/amd64,linux/arm64 \
  --registry registry.example.com:15000 --push
# 2) 全部节点组件（node-agent 可用 MAAS_AGENT_PLATFORMS 单独覆盖）
bash deploy/scripts/build-components.sh --role all --platform linux/amd64,linux/arm64 \
  --registry registry.example.com:15000 --push
# 仅 node-agent
bash deploy/scripts/build-components.sh --role node-agent \
  --platform linux/amd64,linux/arm64 --registry registry.example.com:15000 --push
# 查看角色列表
bash deploy/scripts/build-components.sh --list
```

### 变量
| 变量 | 默认 | 说明 |
|---|---|---|
| `MAAS_PLATFORMS` | `linux/amd64,linux/arm64` | 组件默认平台集 |
| `MAAS_AGENT_PLATFORMS` | 随 `MAAS_PLATFORMS` | node-agent 专用平台集 |
| `MAAS_BASE_VENDOR` | `cpu` | 基础镜像 vendor |

### 跨架构构建前置
```bash
docker run --privileged --rm tonistiigi/binfmt --install all   # 安装 qemu binfmt
docker buildx imagetools inspect registry.example.com:15000/maas/node-agent:0.4.8  # 验证含 amd64/arm64
```

## 四、节点更新安全校验
- 节点注册时上报 `env.arch`，控制面归一化（`x86_64→amd64`、`aarch64→arm64`）并展示。
- `POST /api/v1/nodes/{id}/update-agent` 会先查询期望 node-agent 镜像 manifest：
  - 若镜像**缺少节点架构** → 拒绝并提示"请构建多架构镜像后重试"；
  - registry 不可达/单架构 manifest 无法判定时，交由节点上报结果。
- 这样避免"看似更新成功、实际 arm64 无镜像"的静默失败。

## 五、CI
- `.github/workflows/multiarch-build.yml`、`.gitee/workflows/multiarch-build.yml`：手动/标签触发，`setup-buildx` + binfmt，构建 `node-agent`（默认 amd64+arm64）；配置 registry 凭据时推送，否则仅构建校验。

## 六、排障
| 现象 | 处理 |
|---|---|
| arm64 节点更新失败 | 确认 node-agent 镜像含 `linux/arm64`；`build-multiarch.sh` 重建 |
| `exec format error` | 拉到了异架构镜像；确认 manifest list 与 `MAAS_PLATFORMS` |
| 组件镜像仅 amd64 | 用 `build-multiarch.sh` 重推，勿用 compose 单架构 build 产出的镜像做多节点分发 |
| 构建慢 | 减少 Tier2 架构、启用 registry 构建缓存（`MAAS_BUILD_CACHE=1`） |
| Docker 因 daemon.json 非法无法启动 | `sudo bash deploy/scripts/fix-docker-insecure-registry.sh --registry <host:port>` |

> 相关：`docs/ref/deploy-env.md`、`docs/ref/node-arm64-deploy.md`、`deploy/scripts/{build-base.sh,build-components.sh,build-multiarch.sh}`。

## 七、版本对齐与节点升级

- `MAAS_RELEASE_TAG` 统一节点侧组件镜像 tag；`MAAS_AGENT_IMAGE` 指定期望 node-agent（tag=版本）。
- **一键接入默认强制拉取并对齐**：新节点接入即最新；已接入节点重跑接入命令会拉取期望镜像并重建容器（升级，不再“存在即跳过”）。
- 控制面安装脚本注入 `INJECTED_AGENT_IMAGE/INJECTED_AGENT_VERSION`；`GET /api/v1/nodes/join-command` 返回 `agentImage`。
- `update-agent` 前校验镜像含节点架构（见第四节），缺失即拒绝。
- 离线：`MAAS_OFFLINE=1` 使用本地镜像；`MAAS_IMAGE_TAR` 离线导入。

> **node-agent 基础镜像**：默认 `python:3.12-slim`（需 Python>=3.12；flavor 基础为 3.10 不适用），可用 `NODE_AGENT_BASE_IMAGE` 覆盖；Dockerfile 内置 `video/render` 组，供容器 `group_add` 使用。多架构构建需 `--registry <host:port>`。

## node-agent 多架构构建（规范命令）
```bash
# 在 deploy/scripts 下执行
./build-components.sh --role node-agent --platform linux/amd64,linux/arm64 \
  --registry registry.example.com:15000 --tag 0.4.9
```
- 说明：提供 `--registry` 时脚本走 buildx 多架构**推送**（无需 `--single`）；基础镜像默认 `python:3.12-slim`（可用 `NODE_AGENT_BASE_IMAGE` 覆盖），Dockerfile 内置 `video/render` 组。
- 本机实测：成功推送 `registry.example.com:15000/maas/node-agent:0.4.9`。

## 八、image-builder 扫描程序打包（设计规约）

**结论：扫描程序（trivy/syft）必须随 image-builder 镜像一起打包**，不使用外挂容器或运行时下载。

- 论据：
  - image-builder 运行在算力节点，用于构建应用/AI 镜像，单个 AI 镜像常达 10GB；节点磁盘本就为大镜像预留。
  - trivy + syft 合计仅几十 MB，与 AI 镜像不在一个数量级，打包带来的体积增量可忽略。
  - 外挂容器/运行时下载→稳定性与可复现性不足，且增加运维负担。
- 边界：**大体积、频繁更新的 trivy 漏洞库不内置**（~1.5GB），通过内网 OCI 提供：将 `aquasec/trivy-db:2` 推送为 `<registry>/maas/trivy-db:2`，builder env 设 `TRIVY_DB_REPOSITORY`、`TRIVY_INSECURE=true`；syft 无需库。
- 职责：**结构分析**用 syft 生成 SBOM（构件/特征，不依赖漏洞库）；**安全扫描**用 trivy 生成 SBOM+漏洞。builder 上报 `tools`，image-service 按节点能力派发（无 trivy 不派发安全扫描）。
- 版本：`runtimes/image-builder/Dockerfile.security` 固定工具来源（syft 固定 digest；trivy/cosign 标签随内网镜像源），可经 `ARG` 覆盖。构建：

```bash
# 1) 主镜像（应用代码）
BASE_IMAGE=python:3.12-slim ./build-components.sh --role image-builder   --registry registry.example.com:15000 --tag 0.1.0 --push
# 2) 安全叠加（trivy+syft+cosign，多架构）
BASE_IMAGE=registry.example.com:15000/maas/image-builder:0.1.0 ./build-components.sh   --role image-builder --security --registry registry.example.com:15000 --tag 0.1.0 --push
```

## 九、Trivy 漏洞库（DB）供应与更新

- **原则**：DB（trivy-db / trivy-java-db）作为**预置工具镜像**随环境交付，不依赖外网；与 `trivy`/`cosign` 同走目录 `category: tool` → 目标 `public/base/tool/trivy-db[|trivy-java-db]`。
- **供应**：`deploy/images/catalog.yaml` 已含两条；部署后拉取即入内网 zot。也可执行 `REGISTRY=<host:15000> bash deploy/scripts/sync-trivy-db.sh`（拉最新→push 内网）。
- **自动注入**：`ComponentEnvResolver` 为 image-builder 自动注入 `TRIVY_DB_REPOSITORY=<registry>/public/base/tool/trivy-db:2`、`TRIVY_JAVA_DB_REPOSITORY=.../trivy-java-db:1`、`TRIVY_INSECURE=true`（用户 env 可覆盖）。
- **更新**：定时任务或手动重跑 `sync-trivy-db.sh`／在「基础镜像」列表对 `trivy-db`、`trivy-java-db` 执行「重新拉取」，刷新 digest。trivy 二进制版本与 DB schema tag 需配对升级。
- **大镜像**：builder 建议 ≥16GB 内存；syft 降低并发（`MAAS_BUILDER_SYFT_PARALLELISM`）；扫描超时 `MAAS_BUILDER_SCAN_TIMEOUT`（默认 3600s）。

### 现网导入 trivy DB 条目（操作步骤）
1. `bash deploy/scripts/catalog-sync.sh`（解析 digest，生成 `catalog.lock.yaml` 与 `R__base_image_catalog.sql`）。
2. `docker compose restart image-service`：`BaseImageSeeder` 读 `/app/images/catalog.lock.yaml` 幂等注册 `trivy-db`/`trivy-java-db`（repository=`public/base/tool/*`）。
3. 在「基础镜像」列表对两者执行「拉取/重拉」入内网 zot（或 `REGISTRY=<host> bash deploy/scripts/sync-trivy-db.sh` 直接推送）。
4. image-builder 由 `ComponentEnvResolver` 自动指向 `public/base/tool/trivy-db:2`、`trivy-java-db:1`。
5. **注意**：trivy-db/java-db 是 **OCI 数据制品**（artifactType 非容器镜像），**不支持结构分析/安全扫描**；系统在检视时自动识别并标记 `artifact=true`，概览显示「数据制品」，隐藏扫描入口、接口返回明确拒绝。

## 运行时组件多架构与版本自增（0.2.1+）

- **多架构**：预置运行时组件（model-ollama-worker/model-trainer/model-compressor/dataset-importer/model-puller/inference-worker/scanner）默认 **linux/amd64 + linux/arm64** 构建并推送本地仓库；ROCm 加速变体（如 `model-compressor:0.2.16-cap` / `0.2.16-gguf-cap`）因上游 ROCm/llama.cpp 仅 amd64，按例外登记。
- **基础镜像**：运行时组件使用多架构基础镜像 `python:3.12-slim`（`RUNTIME_BASE_IMAGE` 可覆盖），避免平台 flavor 单架构限制。
- **版本自增**：每次发布前小版本 +1（`major.minor.patch`，patch 上限 9999），同步更新 `deploy/docker-compose/.env` 的 `MAAS_RELEASE_TAG` 与 `deploy/images/components.yaml` 的 `defaultTag`。
- **Java 管理面/应用服务**：使用独立 `MAAS_SERVICE_TAG`，由 `deploy/scripts/build-services.sh` 默认 bump patch，并同步 compose 与 Helm `global.serviceImageTag`；不要再手写服务镜像 tag。
- **compress-service / serving-service 多架构**：`compress-service:0.1.38-p1`、`serving-service:0.1.18` 已发布 `amd64+arm64` manifest list；预构建 jar 后用各服务 `Dockerfile.multiarch` + `--build-context app=<jar目录>` 构建（避免 QEMU 下跑 Maven），命令见 Dockerfile 头部注释。
- **Python/runtime 组件**：镜像以各组件版本和 `*_IMAGE@sha256` 固定；`MAAS_RELEASE_TAG` 只作为运行时批次 fallback，不再承担组件版本事实源。
- **脚本**：
  - `deploy/scripts/bump-release-tag.sh`（`--print` 打印下一个版本；否则写回 .env + components.yaml）
  - `deploy/scripts/build-runtimes.sh`（默认 bump 后多架构构建全部预置运行时；scanner 先基础后 `--security` 叠加 trivy/syft）
- **scanner 注意**：安全叠加镜像必须以 `scanner` 基础镜像为 base（`Dockerfile.security` 显式 `ENTRYPOINT`/`HEALTHCHECK`），不可用 `RUNTIME_BASE_IMAGE` 覆盖。

## 局部构建（快通道，备忘）

> 小型功能优化的快速响应：**只构建受影响的一两个运行组件，多架构，不升级小版本**。
> 全量 `build-runtimes.sh`（bump 小版本 + 全部构建）通常 10–20 分钟，仅在**发布一批变更**时使用。

### 单组件构建（不升级版本）
```bash
# 只构建 model-puller（amd64+arm64，复用当前 MAAS_RELEASE_TAG）
bash deploy/scripts/build-runtime.sh model-puller
# scanner 安全叠加（先基础后安全；脚本自动以 scanner 基础镜像为 base）
bash deploy/scripts/build-runtime.sh scanner --security
# 指定 tag / 平台
bash deploy/scripts/build-runtime.sh model-ollama-worker --tag 0.2.2 --platform linux/amd64,linux/arm64
```
- 基础镜像默认 `python:3.12-slim`（多架构）；`RUNTIME_BASE_IMAGE` 可覆盖。
- 脚本等价于：
  `BASE_IMAGE=python:3.12-slim bash deploy/scripts/build-components.sh --role <role> --tag <当前版本> --platform linux/amd64,linux/arm64 --registry <host:15000> --push`

### 重建受影响实例
```bash
cd deploy/docker-compose && docker compose up -d --force-recreate model-puller
```
（`scanner` 需先基础后安全两步；`model-puller` 等名称即 compose 服务名。）

### 何时才用全量 + 升级小版本
- 多条运行时组件变更、或需要对外发布新版本号时：`bash deploy/scripts/build-runtimes.sh`（自动 patch +1，上限 9999，并同步 `.env`/`components.yaml`）。
- 仅单组件小改：用上面的快通道，**保持版本不变**（镜像 tag 指向已推送的同名版本，按不可变约定建议仍以新 tag 覆盖仅限内部补丁；如需严格不可变则显式 `--tag` 递增）。

### 注意
- 多架构需 `qemu-aarch64`（`docker run --privileged --rm tonistiigi/binfmt --install arm64` 已注册）。
- scanner 安全叠加必须以 `scanner` 基础镜像为 base，勿用 `RUNTIME_BASE_IMAGE` 覆盖（否则丢失 ENTRYPOINT/模块）。

### 局部构建后同步本地标签（避免 compose 用旧层）
运行时组件在 `runtime.yml` 中引用**本地镜像名**（如 `maas/model-puller:${MAAS_RELEASE_TAG}`），而构建是推送到 registry。重建容器前请先拉取/同步本地标签，否则会继续使用旧本地层：
```bash
docker pull ${MAAS_REGISTRY_PUBLIC_URL:-registry.example.com:15000}/maas/model-puller:0.2.2
docker tag  ${MAAS_REGISTRY_PUBLIC_URL:-registry.example.com:15000}/maas/model-puller:0.2.2 maas/model-puller:0.2.2
docker compose up -d --force-recreate model-puller
```
（或 `docker compose pull model-puller` 后重建。）

## 八、策略：多架构默认、单架构例外（备忘，2026-10-13）

**默认必须多架构**：所有发布到节点侧（`components.yaml`/`runtime.yml`）的镜像，一律以 registry manifest list 发布（`linux/amd64,linux/arm64`，GPU 依基础镜像另计）。**单架构是例外**，且必须可追溯。

- 例外判定：**基础镜像本身缺 arm64** 或上游 GPU 栈仅 amd64；此时显式以 `MAAS_PLATFORMS=linux/amd64` 构建，并在本文件注册例外与原因。
- 反例（已发生）：`maas/node-agent:0.4.14/0.4.15/0.4.16` 曾以 amd64 单架构构建，导致 **arm64 节点（jetson）无法升级 node-agent**（缺少节点架构镜像）。`0.4.17` 已恢复多架构；arm64 节点可正常升级。
- CPU 厂商无关：同架构一套底座共享给 Intel/AMD/海光；IPEX/AMX 作能力/变体（`-ipex`），不按品牌切底座。
- 命名/平台校验：`bash deploy/scripts/check-image-platforms.sh`（多架构不带后缀；arm64 单架构必须 `-arm64`）。
- 校验：`docker buildx imagetools inspect <ref>` 或
  `curl -H 'Accept: application/vnd.oci.image.index.v1+json' http://<registry>/v2/<repo>/manifests/<tag>` 应含 `linux/amd64` 与 `linux/arm64`。
- `maas/security-clamd`：默认不构建/不启用；改用多架构 `debian:bookworm-slim` 后可按需本地构建：`bash deploy/scripts/build-clamav.sh --platform linux/amd64,linux/arm64 --registry <registry> --push`。
- `maas/image-scanner:*-sec`（安全叠加：trivy/syft 上游多为 amd64）：**amd64 单架构例外**；plain `image-scanner` 无 trivy/syft，将 `tools=(none)` 且**无法领取 full 扫描任务**，部署时必须使用 `-sec` 镜像。
- `maas/model-provenance`：已改为**多架构**——默认走 `runtimes/provenance/Dockerfile.fast`，其底座为**受治理底座**
  `public/base/runtime/python-torch:3.12-2.4.0-cpu`（Python 3.12 + torch 2.4.0 CPU，多架构、按 digest 锁定、入基础镜像目录），
  与 trainer 发布解耦；备用 `runtimes/provenance/Dockerfile`（`python:3.12-slim` 现装 torch，多架构但慢）。

## 九、node-agent 版本唯一事实源（备忘，2026-10-13）

- **唯一事实源**：控制面 `maas.node.agent-image`（env `MAAS_AGENT_IMAGE`，见 `deploy/docker-compose/.env`）。
- 下发链路：`GET /nodes/join-command` 取该值为 `agentImage` → 安装脚本经 `injectDefaults` 注入 `INJECTED_AGENT_IMAGE`/`INJECTED_AGENT_VERSION` → 脚本以 env/参数覆盖优先，**不得硬编码版本**。
- 反例（已发生）：Windows `install-node-agent.ps1` 曾硬编码 `node-agent:0.1.0` 且忽略注入值 → 一键接入始终拉旧版。已修复为读取 `MAAS_AGENT_IMAGE`→`INJECTED_AGENT_IMAGE`→（仅版本时）`<registry>/maas/node-agent:<ver>`，无值时直接报错。
- 校验：`bash deploy/scripts/check-agent-version.sh`（扫描 `deploy/scripts` 中硬编码 `node-agent:<x.y>`）；`bash deploy/scripts/check-agent-platforms.sh`（要求 amd64+arm64 多架构）。
- 发布要求：node-agent 必须多架构；`0.4.31` 曾漏 arm64 导致 Jetson 无法更新，`0.4.33` 已恢复 amd64+arm64。
- 更新检测：目标 manifest 缺节点架构时返回 `reason=no_arch_image`，不展示为“可更新”。
- CI：`.github/workflows/ci.yml` 与 `.workflow/ci.yml` 的 `guards`/`repo-guards` job 执行 `check-runtime-types.sh` 与 `check-agent-version.sh`（另有 `check-runtime-types.sh` 校验 `components.yaml`⊆Java 枚举、Java↔Python 枚举一致）。

## 十、矩阵口径与发布校验（2026-10-13）
- 矩阵单元 = **accelerator × arch × role**；`vendor` 仅加速器栈别名；CPU 只按架构分。
- 例外注册：`docs/exceptions/platform-exceptions.md`（clamd/scanner-sec/CUDA/ROCm/CANN/Jetson/当前 job 镜像单架构）。
- 声明修正：全部 spec 模板 `platforms` 已改为事实 `[linux/amd64]`；架构覆盖变化**升版本**。
- 发布校验：`CONTROL=<url> MAAS_TOKEN=<jwt> bash deploy/scripts/check-built-platforms.sh <buildId>`（声明 ≠ 产物则阻断）。
- 已落地（CPU）：`image-builder:0.2.7`（**amd64+arm64**）内置 `buildctl`，`spec.platforms` **驱动构建**（>1 平台自动切 buildctl）；依赖 `buildkitd`（privileged + HTTP registry 配置），builder 设 `MAAS_BUILDER_BACKEND=buildctl`、`BUILDKIT_HOST`。
- 部署/运维（标准）：`bash deploy/scripts/deploy-buildkit-pair.sh --node <nodeId>`（buildkit 受控 privileged + image-builder，unix socket）；宿主手工容器已移除，不保留双轨。详见 `docs/ref/buildkitd-runbook.md`。
- CPU 多架构已出 `cpu-0.2.8`（amd64+arm64，arm64 import 冒烟通过）；GPU 维持单架构、原生节点构建。
- 待办：压缩/推理等历史单架构镜像按需重建；回退策略开关。

## 十点五、构建纪律（避免缓存失效，务必遵守）

> 实测（2026-10-16）：**同 builder 并发两个构建**时，registry 缓存 import/export 互相竞争，后到的一方 `CACHED` 数为 0 → 全量重建（185–861s）；**串行**时命中缓存仅 **7–30s**。

- **同一 flavor / 同一 builder 同一时刻只跑一个构建**（已由 `BuildDispatchPolicy` 串行守卫兜底：busy 节点不派发、dispatcher 指派前检查 busy）；
- **批量改动后一次性 bump tag**：每 bump 一次即产生新镜像层，频繁 bump 会产生大量重复构建（如需多次试错，先在本地/单架构验证，最后统一 bump）；
- **固定基础镜像 digest（硬要求）**：规格模板必须提供 `baseImageDigest`；`baseImageOrigin=local` 时**禁止移动 tag**（`latest/nightly/dev/main/master/edge/…`），请用 `repo@sha256:…` 或版本 tag。守卫：`bash deploy/scripts/check-base-image-pin.sh`。
- **DRIFT 策略（`catalog-verify.sh`）**：
  - 浮动 tag（`latest/nightly` 等、或 tag 不含数字如 `full-cuda`）与显式 `driftPolicy: "warn"` 的条目 → **告警**（不失败）；上游不可解析（离线/registry 抖动）→ 告警；
  - 其余（版本锚定 tag）上游 digest 变化 → **DRIFT 失败**；`VERIFY_STRICT=1` 时告警也视为失败（CI 用）；
  - **规格 pin 交叉校验**：local 规格的 `baseImageDigest` 必须等于 `catalog.yaml` 中该底座的 `pinnedDigest`（如 `rocm-pytorch`）。
  - 策略与固定值均以 `deploy/images/catalog.yaml` 为准（lock 仅记录观测 digest）。
- **arm64 leg**：当前走 QEMU 仿真；如需提速，可给 arm64 节点部署 buildkit+image-builder 做原生构建。
- 排障看事件流：`CACHED` 行数量 = 缓存命中度；`0` 即未命中（多为并发或基础镜像变化）；
- **BuildKit GC**：默认保留 14 天/60GB（上限 100GB），见 `docs/ref/buildkitd-runbook.md`；**禁止清理** registry 缓存仓 `maas/cache/builder:buildcache`。

## 十点六、原生多架构构建（消除 QEMU）

默认多架构构建由单节点 BuildKit 完成，arm64 段在 amd64 节点上走 **QEMU 仿真**（慢、缓存易失效）。原生流程把多架构拆成单平台任务，派到对应架构节点构建，再合并 manifest：

```bash
MAAS_TOKEN=<jwt> bash deploy/scripts/build-multiarch-native.sh \
  --spec deploy/images/spec-templates/65-train-diffusion-cpu.json \
  --tag diff-cpu-0.1.13
# 可选：--amd-node 9c06c0cc55fb --arm-node f49b30cf994f
```

要点：
- **前提**：两个架构节点各自部署 buildkit+image-builder（`deploy-buildkit-pair.sh --node <id>`），且版本 **≥0.2.15**（不再写 `# syntax=docker/dockerfile:1`，离线不会拉 docker.io 前端）；
- 中间 tag：`<tag>-build-amd64` / `<tag>-build-arm64`（保留供追溯；最终 `<tag>` 为 OCI index，含两平台）；
- 合并走 registry HTTP API（`PUT /v2/.../manifests/<tag>`，无需 buildx/TLS）；
- 实测（2026-10-17）：amd64 段 10s（缓存命中）、arm64 段在 jetson **原生** 360s；最终 index 平台 `['amd64','arm64']`，arm64 训练任务验证通过；
- 注意：删除中间 tag 时**不要按 digest 删除**（与最终 index 共享 manifest）；如需清理，先删最终 tag 再删中间 tag。

## 十一、组件化成对部署（buildkit + image-builder）
- 角色对：`role=buildkit`（**受控 privileged**）+ `role=image-builder`（非特权），同节点，经 **unix socket** 连接（共享卷 `<socket-dir>:/run/buildkit`）。
- 一键：`MAAS_TOKEN=<jwt> bash deploy/scripts/deploy-buildkit-pair.sh --node <nodeId> [--registry ...]`。
- 受控特权：node-service 白名单——**仅 `buildkit` 允许 `privileged=true`**（其余拒绝并审计）；`ComponentSpec.privileged` 经协议透传，node-agent 设置 `Privileged`。
- 版本锁步：`buildkit` 与 `image-builder` 的 `defaultTag` 必须一致（`check-buildkit-version.sh`，已入 CI）。
- `image-builder` 仍可单独以 `docker-api` 后端做单架构构建（不需要 buildkitd）。

## 附：构建分层与缓存最佳实践（2026-10-16）

**问题**：仅改动 trainer 源码（wheel）却耗时数分钟、出现依赖“重装/卸载”。

**诊断**：框架依赖层**已命中缓存**；耗时来自最后安装 wheel 的层——
trainer/sdk 的**运行依赖**（pydantic-settings、python-dotenv 等）未前置，装 wheel 时 pip 现场下载/安装；且 `--no-cache-dir` 使 pip 无本地缓存可用。

**约定**：
1. **依赖前置**：wheel 的运行依赖必须写入 flavor 的 `build.frameworks`（`pydantic/pydantic-settings/python-dotenv/websockets/minio/structlog/prometheus-client` 等，单一事实源见 `check-trainer-deps.sh`）。wheel 安装应“依赖已满足”，不再下载。
2. **BuildKit 缓存挂载**：渲染器给 pip/apt 加 `--mount=type=cache,target=/root/.cache/pip|/var/cache/apt|/var/lib/apt/lists`，并去 `--no-cache-dir`（`dockerfile.py`）。
3. **层顺序**：`FROM → ENV → apt → frameworks (依赖) → pip wheels (源码) → files/env/postBuild → healthcheck/entrypoint`，源码尽量靠后。
4. **前端语法指令可选**：离线环境**不要**默认写 `# syntax=docker/dockerfile:1`（会拉 docker.io 前端失败）；如需显式前端，设 `MAAS_DOCKERFILE_FRONTEND=<本地镜像 ref>`。
5. **平台**：本地/开发构建显式 `--platform linux/amd64`；发布再构建多架构（避免 qemu）。
6. **缓存导出**：本地迭代可关 `--export-cache`（发布流水线开启）。

**实测**：新增依赖后首次构建 594s（冷装）；随后**仅改 trainer 源码**构建 **21s**（42 步 CACHED，仅下载 trainer wheel ~131KB）。
**Jetson（spec59 内联 Dockerfile）**：已同步套用——补 `python-dotenv`、pip `--mount=type=cache` 缓存挂载、trainer wheel 对齐 `0.1.51`，发布 `cuda-jetson-0.2.19-arm64`。
