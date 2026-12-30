[English](./multi-arch-build.en.md) | [简体中文](./multi-arch-build.md)

# Multi-Architecture Image Builds (Node Components)

> Solves: ARM64 and other non-amd64 compute nodes cannot update node-agent / node runtime components.
> Principle: All components **deployed outside management-plane nodes** are published as **registry manifest lists (multi-arch)**; nodes automatically pull the architecture matching themselves.

## 1. Mainstream CPU Architecture List

| Level | Platform | Notes |
|---|---|---|
| Tier1 (default) | `linux/amd64`, `linux/arm64/v8` | Covers x86_64 and aarch64 servers |
| Tier2 (optional) | `linux/arm/v7`, `linux/ppc64le`, `linux/s390x` | Extend via `MAAS_PLATFORMS` |
| Tier3 (experimental) | `linux/riscv64`, `linux/386`, `linux/mips64le` | On demand |

> GPU engines (CUDA/ROCm, e.g. vLLM/ROCm base images) are mostly **amd64** upstream; CPU components and base images are multi-arch.

## 2. Node-Side Component List (all require multi-arch)

| Role | Directory | Default Architecture |
|---|---|---|
| `node-agent` | `runtimes/node-agent` | amd64 + arm64 |
| `model-puller` | `runtimes/model-puller` | amd64 + arm64 |
| `dataset-importer` | `runtimes/dataset-importer` | amd64 + arm64 |
| `model-trainer` | `runtimes/model-trainer` | CPU multi-arch; GPU depends on base image |
| `model-ollama-worker` | `runtimes/model-ollama-worker` | CPU multi-arch; GPU only for Ollama engine |
| `inference-worker` | `runtimes/inference-worker` | CPU multi-arch; GPU depends on base image |
| `model-compressor` | `runtimes/model-compressor` | CPU multi-arch; ROCm `cap`/`gguf-cap` variants are amd64 exceptions |
| `image-builder` | `runtimes/image-builder` | amd64 + arm64 |

## 3. Build Methods

### One-Click (Recommended)
```bash
# 默认 amd64+arm64，构建基础镜像 + 全部组件并推送 registry
REGISTRY=registry.example.com:15000 bash deploy/scripts/build-multiarch.sh
# 自定义平台与标签
REGISTRY=registry.example.com:15000 bash deploy/scripts/build-multiarch.sh \
  --platform linux/amd64,linux/arm64 --tag 0.4.8 --vendor cpu
```

### Step by Step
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

### Variables
| Variable | Default | Notes |
|---|---|---|
| `MAAS_PLATFORMS` | `linux/amd64,linux/arm64` | Default platform set for components |
| `MAAS_AGENT_PLATFORMS` | Follows `MAAS_PLATFORMS` | Dedicated platform set for node-agent |
| `MAAS_BASE_VENDOR` | `cpu` | Base image vendor |

### Cross-Architecture Build Prerequisites
```bash
docker run --privileged --rm tonistiigi/binfmt --install all   # 安装 qemu binfmt
docker buildx imagetools inspect registry.example.com:15000/maas/node-agent:0.4.8  # 验证含 amd64/arm64
```

## 4. Node Update Safety Verification
- When registering, nodes report `env.arch`; the control plane normalizes it (`x86_64→amd64`, `aarch64→arm64`) and displays it.
- `POST /api/v1/nodes/{id}/update-agent` first queries the expected node-agent image manifest:
  - If the image **lacks the node's architecture** → reject and prompt "please build a multi-arch image and retry";
  - When the registry is unreachable or a single-arch manifest cannot be determined, the node reports the result.
- This avoids the silent failure where the update "looks successful but there is actually no arm64 image".

## 5. CI
- `.github/workflows/multiarch-build.yml`, `.gitee/workflows/multiarch-build.yml`: triggered manually/by tags, using `setup-buildx` + binfmt to build `node-agent` (default amd64+arm64); pushes when registry credentials are configured, otherwise builds only for verification.

## 6. Troubleshooting
| Symptom | Resolution |
|---|---|
| arm64 node update fails | Confirm the node-agent image contains `linux/arm64`; rebuild with `build-multiarch.sh` |
| `exec format error` | Pulled a wrong-architecture image; confirm the manifest list and `MAAS_PLATFORMS` |
| Component image is amd64-only | Re-push with `build-multiarch.sh`; do not distribute images built by single-arch compose builds across nodes |
| Slow builds | Reduce Tier2 architectures, enable registry build cache (`MAAS_BUILD_CACHE=1`) |
| Docker fails to start due to invalid daemon.json | `sudo bash deploy/scripts/fix-docker-insecure-registry.sh --registry <host:port>` |

> Related: `docs/ref/deploy-env.en.md`, `docs/ref/node-arm64-deploy.md`, `deploy/scripts/{build-base.sh,build-components.sh,build-multiarch.sh}`.

## 7. Version Alignment and Node Upgrades

- `MAAS_RELEASE_TAG` unifies node-side component image tags; `MAAS_AGENT_IMAGE` specifies the expected node-agent (tag = version).
- **One-click onboarding pulls and aligns by default**: newly onboarded nodes are immediately at the latest version; re-running the onboarding command on already-onboarded nodes pulls the expected image and recreates the container (upgrade, no longer "skip if exists").
- The control-plane installation script injects `INJECTED_AGENT_IMAGE/INJECTED_AGENT_VERSION`; `GET /api/v1/nodes/join-command` returns `agentImage`.
- Before `update-agent`, verify the image contains the node architecture (see Section 4); reject if missing.
- Offline: `MAAS_OFFLINE=1` uses local images; `MAAS_IMAGE_TAR` for offline import.

> **node-agent base image**: defaults to `python:3.12-slim` (requires Python>=3.12; flavor bases on 3.10 do not apply), can be overridden via `NODE_AGENT_BASE_IMAGE`; the Dockerfile includes the `video/render` group for container `group_add` use. Multi-arch builds require `--registry <host:port>`.

## node-agent Multi-Arch Build (Canonical Command)
```bash
# 在 deploy/scripts 下执行
./build-components.sh --role node-agent --platform linux/amd64,linux/arm64 \
  --registry registry.example.com:15000 --tag 0.4.9
```
- Notes: when `--registry` is provided, the script uses buildx multi-arch **push** (no need for `--single`); the base image defaults to `python:3.12-slim` (overridable via `NODE_AGENT_BASE_IMAGE`), and the Dockerfile includes the `video/render` group.
- Local verification: successfully pushed `registry.example.com:15000/maas/node-agent:0.4.9`.

## 8. Bundling Scanner Programs in image-builder (Design Spec)

**Conclusion: scanner programs (trivy/syft) MUST be bundled with the image-builder image**, not sidecar containers or runtime downloads.

- Rationale:
  - image-builder runs on compute nodes and builds application/AI images; a single AI image often reaches 10GB, and node disks are already reserved for large images.
  - trivy + syft total only tens of MB, orders of magnitude smaller than AI images, so the size overhead of bundling is negligible.
  - Sidecar containers/runtime downloads → insufficient stability and reproducibility, and increased operational burden.
- Boundary: **do not bundle the large, frequently updated trivy vulnerability database** (~1.5GB); provide it via the internal OCI registry: push `aquasec/trivy-db:2` as `<registry>/maas/trivy-db:2`, and set `TRIVY_DB_REPOSITORY` and `TRIVY_INSECURE=true` in the builder env; syft requires no database.
- Responsibilities: **structural analysis** uses syft to generate an SBOM (components/features, no vulnerability DB dependency); **security scanning** uses trivy to generate an SBOM + vulnerabilities. The builder reports `tools`, and image-service dispatches according to node capabilities (no security scans dispatched if trivy is missing).
- Versions: `runtimes/image-builder/Dockerfile.security` pins tool sources (syft pinned by digest; trivy/cosign tags follow the internal mirror), overridable via `ARG`. Build:

```bash
# 1) 主镜像（应用代码）
BASE_IMAGE=python:3.12-slim ./build-components.sh --role image-builder   --registry registry.example.com:15000 --tag 0.1.0 --push
# 2) 安全叠加（trivy+syft+cosign，多架构）
BASE_IMAGE=registry.example.com:15000/maas/image-builder:0.1.0 ./build-components.sh   --role image-builder --security --registry registry.example.com:15000 --tag 0.1.0 --push
```

## 9. Trivy Vulnerability Database (DB) Supply and Updates

- **Principle**: DBs (trivy-db / trivy-java-db) are delivered with the environment as **prebuilt tool images**, without relying on the external Internet; like `trivy`/`cosign`, they follow catalog `category: tool` → target `public/base/tool/trivy-db[|trivy-java-db]`.
- **Supply**: `deploy/images/catalog.yaml` already contains both entries; after deployment, pulling them brings them into the internal zot. You can also run `REGISTRY=<host:15000> bash deploy/scripts/sync-trivy-db.sh` (pull latest → push to internal registry).
- **Automatic injection**: `ComponentEnvResolver` automatically injects `TRIVY_DB_REPOSITORY=<registry>/public/base/tool/trivy-db:2`, `TRIVY_JAVA_DB_REPOSITORY=.../trivy-java-db:1`, and `TRIVY_INSECURE=true` for image-builder (user env can override).
- **Update**: periodically or manually re-run `sync-trivy-db.sh` / perform "Re-pull" on `trivy-db` and `trivy-java-db` in the "Base Images" list to refresh digests. The trivy binary version and DB schema tag must be upgraded in pairs.
- **Large images**: builder is recommended to have ≥16GB memory; reduce syft concurrency (`MAAS_BUILDER_SYFT_PARALLELISM`); scan timeout `MAAS_BUILDER_SCAN_TIMEOUT` (default 3600s).

### Importing Trivy DB Entries in an Existing Environment (Procedure)
1. `bash deploy/scripts/catalog-sync.sh` (resolve digests, generate `catalog.lock.yaml` and `R__base_image_catalog.sql`).
2. `docker compose restart image-service`: `BaseImageSeeder` reads `/app/images/catalog.lock.yaml` and idempotently registers `trivy-db`/`trivy-java-db` (repository=`public/base/tool/*`).
3. In the "Base Images" list, perform "Pull/Re-pull" on both to bring them into the internal zot (or `REGISTRY=<host> bash deploy/scripts/sync-trivy-db.sh` to push directly).
4. image-builder is automatically pointed to `public/base/tool/trivy-db:2`, `trivy-java-db:1` by `ComponentEnvResolver`.
5. **Note**: trivy-db/java-db are **OCI data artifacts** (artifactType is not a container image) and **do not support structural analysis/security scanning**; when inspecting, the system automatically identifies and marks them `artifact=true`, the overview shows "Data Artifact", scan entry points are hidden, and the API returns an explicit rejection.

## Runtime Component Multi-Architecture and Version Auto-Increment (0.2.1+)

- **Multi-arch**: Prebuilt runtime components (model-ollama-worker/model-trainer/model-compressor/dataset-importer/model-puller/inference-worker/scanner) are built and pushed to the local registry as **linux/amd64 + linux/arm64** by default; ROCm-accelerated variants (e.g. `model-compressor:0.2.16-cap` / `0.2.16-gguf-cap`) are registered as exceptions because upstream ROCm/llama.cpp is amd64-only.
- **Base image**: Runtime components use the multi-arch base image `python:3.12-slim` (overridable via `RUNTIME_BASE_IMAGE`), avoiding platform flavor single-arch limitations.
- **Version auto-increment**: Before each release, increment the minor version by 1 (`major.minor.patch`, patch max 9999), and update `MAAS_RELEASE_TAG` in `deploy/docker-compose/.env` and `defaultTag` in `deploy/images/components.yaml` in sync.
- **Java management plane/application services**: Use an independent `MAAS_SERVICE_TAG`; `deploy/scripts/build-services.sh` bumps the patch by default and synchronizes compose and Helm `global.serviceImageTag`; do not hand-write service image tags anymore.
- **compress-service / serving-service multi-arch**: `compress-service:0.1.38-p1` and `serving-service:0.1.18` have published `amd64+arm64` manifest lists; after prebuilding the jar, build with each service's `Dockerfile.multiarch` + `--build-context app=<jar目录>` (avoid running Maven under QEMU); commands are in the Dockerfile header comments.
- **Python/runtime components**: Images are pinned by each component's version and `*_IMAGE@sha256`; `MAAS_RELEASE_TAG` is only a runtime batch fallback and no longer the source of truth for component versions.
- **Scripts**:
  - `deploy/scripts/bump-release-tag.sh` (`--print` prints the next version; otherwise writes back to .env + components.yaml)
  - `deploy/scripts/build-runtimes.sh` (bumps then builds all prebuilt runtimes multi-arch by default; scanner builds base first then `--security` overlay trivy/syft)
- **scanner note**: The security overlay image must use the `scanner` base image as its base (`Dockerfile.security` has explicit `ENTRYPOINT`/`HEALTHCHECK`), and must not be overridden by `RUNTIME_BASE_IMAGE`.

## Partial Builds (Fast Path, Memo)

> Fast response for small feature optimizations: **build only the one or two affected runtime components, multi-arch, without bumping the minor version**.
> Full `build-runtimes.sh` (bump minor version + build all) usually takes 10–20 minutes and is only used when **releasing a batch of changes**.

### Single-Component Build (No Version Bump)
```bash
# 只构建 model-puller（amd64+arm64，复用当前 MAAS_RELEASE_TAG）
bash deploy/scripts/build-runtime.sh model-puller
# scanner 安全叠加（先基础后安全；脚本自动以 scanner 基础镜像为 base）
bash deploy/scripts/build-runtime.sh scanner --security
# 指定 tag / 平台
bash deploy/scripts/build-runtime.sh model-ollama-worker --tag 0.2.2 --platform linux/amd64,linux/arm64
```
- Base image defaults to `python:3.12-slim` (multi-arch); overridable via `RUNTIME_BASE_IMAGE`.
- The script is equivalent to:
  `BASE_IMAGE=python:3.12-slim bash deploy/scripts/build-components.sh --role <role> --tag <当前版本> --platform linux/amd64,linux/arm64 --registry <host:15000> --push`

### Recreate Affected Instances
```bash
cd deploy/docker-compose && docker compose up -d --force-recreate model-puller
```
(`scanner` requires base-then-security two steps; names like `model-puller` are compose service names.)

### When to Use Full Build + Minor Version Bump
- When changing multiple runtime components, or when a new version number needs to be published externally: `bash deploy/scripts/build-runtimes.sh` (auto patch +1, max 9999, and syncs `.env`/`components.yaml`).
- For a small single-component change: use the fast path above and **keep the version unchanged** (the image tag points to the already-pushed same version; under the immutability convention, overwriting with a new tag is still recommended only for internal patches; if strict immutability is required, explicitly increment `--tag`).

### Notes
- Multi-arch requires `qemu-aarch64` (`docker run --privileged --rm tonistiigi/binfmt --install arm64` already registered).
- The scanner security overlay must use the `scanner` base image as its base; do not override with `RUNTIME_BASE_IMAGE` (otherwise ENTRYPOINT/modules are lost).

### Sync Local Tags After Partial Builds (Avoid Compose Using Old Layers)
Runtime components in `runtime.yml` reference **local image names** (e.g. `maas/model-puller:${MAAS_RELEASE_TAG}`), while builds push to the registry. Before recreating the container, pull/sync the local tag first; otherwise it will continue using the old local layer:
```bash
docker pull ${MAAS_REGISTRY_PUBLIC_URL:-registry.example.com:15000}/maas/model-puller:0.2.2
docker tag  ${MAAS_REGISTRY_PUBLIC_URL:-registry.example.com:15000}/maas/model-puller:0.2.2 maas/model-puller:0.2.2
docker compose up -d --force-recreate model-puller
```
(Or `docker compose pull model-puller` then recreate.)

## 8. Policy: Multi-Arch by Default, Single-Arch by Exception (Memo, 2026-10-13)

**Multi-arch is mandatory by default**: All images released to the node side (`components.yaml`/`runtime.yml`) are published as registry manifest lists (`linux/amd64,linux/arm64`; GPU depends on the base image separately). **Single-arch is an exception**, and must be traceable.

- Exception criteria: **the base image itself lacks arm64** or the upstream GPU stack is amd64-only; in this case explicitly build with `MAAS_PLATFORMS=linux/amd64` and register the exception and reason in this file.
- Counterexample (has occurred): `maas/node-agent:0.4.14/0.4.15/0.4.16` were built as amd64-only, causing **arm64 nodes (jetson) to be unable to upgrade node-agent** (missing node-architecture image). `0.4.17` has restored multi-arch; arm64 nodes can upgrade normally.
- CPU vendor-agnostic: one base per architecture is shared by Intel/AMD/Hygon; IPEX/AMX are capabilities/variants (`-ipex`), not separate bases per brand.
- Naming/platform checks: `bash deploy/scripts/check-image-platforms.sh` (multi-arch has no suffix; single-arch arm64 must use `-arm64`).
- Verification: `docker buildx imagetools inspect <ref>` or
  `curl -H 'Accept: application/vnd.oci.image.index.v1+json' http://<registry>/v2/<repo>/manifests/<tag>` should contain `linux/amd64` and `linux/arm64`.
- `maas/security-clamd`: disabled by default and not built by default; it now uses the multi-arch `debian:bookworm-slim` base and can be built on demand: `bash deploy/scripts/build-clamav.sh --platform linux/amd64,linux/arm64 --registry <registry> --push`.
- `maas/image-scanner:*-sec` (security overlay: trivy/syft upstream is mostly amd64): **single-arch amd64 exception**; plain `image-scanner` has no trivy/syft, sets `tools=(none)` and **cannot claim full scan tasks**, so the `-sec` image must be used in deployment.
- `maas/model-provenance`: changed to **multi-arch** — defaults to `runtimes/provenance/Dockerfile.fast`, based on the **governed base**
  `public/base/runtime/python-torch:3.12-2.4.0-cpu` (Python 3.12 + torch 2.4.0 CPU, multi-arch, pinned by digest, in the base image catalog),
  decoupled from trainer releases; fallback `runtimes/provenance/Dockerfile` (installs torch on `python:3.12-slim`, multi-arch but slow).

## 9. node-agent Version Single Source of Truth (Memo, 2026-10-13)

- **Single source of truth**: Control plane `maas.node.agent-image` (env `MAAS_AGENT_IMAGE`, see `deploy/docker-compose/.env`).
- Distribution chain: `GET /nodes/join-command` takes this value as `agentImage` → the install script injects `INJECTED_AGENT_IMAGE`/`INJECTED_AGENT_VERSION` via `injectDefaults` → the script prioritizes env/parameter overrides, and **must not hardcode versions**.
- Counterexample (has occurred): Windows `install-node-agent.ps1` once hardcoded `node-agent:0.1.0` and ignored injected values → one-click onboarding always pulled the old version. Fixed to read `MAAS_AGENT_IMAGE`→`INJECTED_AGENT_IMAGE`→(version only) `<registry>/maas/node-agent:<ver>`, and error directly when no value exists.
- Verification: `bash deploy/scripts/check-agent-version.sh` (scans `deploy/scripts` for hardcoded `node-agent:<x.y>`); `bash deploy/scripts/check-agent-platforms.sh` (requires amd64+arm64 multi-arch).
- Release requirement: node-agent must be multi-arch; `0.4.31` once missed arm64 causing Jetson unable to update, and `0.4.33` restored amd64+arm64.
- Update detection: when the target manifest lacks the node architecture, return `reason=no_arch_image`, and do not display as "updatable".
- CI: The `guards`/`repo-guards` jobs in `.github/workflows/ci.yml` and `.workflow/ci.yml` run `check-runtime-types.sh` and `check-agent-version.sh` (in addition, `check-runtime-types.sh` verifies `components.yaml`⊆Java enums and Java↔Python enum consistency).

## 10. Matrix Semantics and Release Verification (2026-10-13)
- Matrix unit = **accelerator × arch × role**; `vendor` is only an accelerator stack alias; CPU is split only by architecture.
- Exception registry: `docs/exceptions/platform-exceptions.md` (clamd/scanner-sec/CUDA/ROCm/CANN/Jetson/current single-arch job images).
- Declaration fixes: `platforms` in all spec templates have been changed to the factual `[linux/amd64]`; architecture coverage changes **bump the version**.
- Release verification: `CONTROL=<url> MAAS_TOKEN=<jwt> bash deploy/scripts/check-built-platforms.sh <buildId>` (block if declaration ≠ output).
- Landed (CPU): `image-builder:0.2.7` (**amd64+arm64**) with built-in `buildctl`, where `spec.platforms` **drives the build** (>1 platform automatically switches to buildctl); depends on `buildkitd` (privileged + HTTP registry configuration), with builder setting `MAAS_BUILDER_BACKEND=buildctl` and `BUILDKIT_HOST`.
- Deployment/Operations (standard): `bash deploy/scripts/deploy-buildkit-pair.sh --node <nodeId>` (buildkit controlled privileged + image-builder, unix socket); manual host containers have been removed, no dual-track retention. See `docs/ref/buildkitd-runbook.md` for details.
- CPU multi-arch has produced `cpu-0.2.8` (amd64+arm64, arm64 import smoke passed); GPU remains single-arch, built natively on nodes.
- TODO: Rebuild historical single-arch images such as compression/inference as needed; rollback policy switch.

## 10.5 Build Discipline (Avoid Cache Invalidation, Must Follow)

> Measured (2026-10-16): When **running two builds concurrently on the same builder**, registry cache import/export competes with each other, and the later one has `CACHED` count of 0 → full rebuild (185–861s); when **serial**, cache hits take only **7–30s**.

- **Run only one build at a time per flavor / per builder** (enforced by `BuildDispatchPolicy` serial guard: busy nodes are not dispatched, and dispatcher checks busy before assigning);
- **Bump the tag once after batch changes**: each bump creates new image layers, and frequent bumps cause many duplicate builds (if you need multiple trial-and-error iterations, verify locally/single-arch first, then bump once at the end);
- **Pin base image digest (hard requirement)**: Spec templates must provide `baseImageDigest`; when `baseImageOrigin=local`, **floating tags are forbidden** (`latest/nightly/dev/main/master/edge/…`); use `repo@sha256:…` or version tags. Guard: `bash deploy/scripts/check-base-image-pin.sh`.
- **DRIFT policy (`catalog-verify.sh`)**:
  - Floating tags (`latest/nightly` etc., or tags without digits such as `full-cuda`) and entries with explicit `driftPolicy: "warn"` → **warning** (no failure); upstream unresolvable (offline/registry flakiness) → warning;
  - Others (version-anchored tags) with upstream digest changes → **DRIFT failure**; when `VERIFY_STRICT=1`, warnings also count as failures (for CI);
  - **Spec pin cross-check**: The `baseImageDigest` of a local spec must equal the `pinnedDigest` of that base in `catalog.yaml` (e.g. `rocm-pytorch`).
  - Both policies and pinned values are governed by `deploy/images/catalog.yaml` (the lock only records observed digests).
- **arm64 leg**: Currently uses QEMU emulation; for speedup, deploy buildkit+image-builder on arm64 nodes for native builds.
- Troubleshoot by event stream: Number of `CACHED` lines = cache hit rate; `0` means miss (mostly concurrency or base image changes);
- **BuildKit GC**: Default retention 14 days/60GB (max 100GB), see `docs/ref/buildkitd-runbook.md`; **do not clean** the registry cache repo `maas/cache/builder:buildcache`.

## 10.6 Native Multi-Arch Builds (Eliminate QEMU)

Default multi-arch builds are done by a single-node BuildKit, with the arm64 leg running **QEMU emulation** on an amd64 node (slow, cache easily invalidated). The native flow splits multi-arch into single-platform tasks, dispatches them to corresponding architecture nodes to build, then merges the manifests:

```bash
MAAS_TOKEN=<jwt> bash deploy/scripts/build-multiarch-native.sh \
  --spec deploy/images/spec-templates/65-train-diffusion-cpu.json \
  --tag diff-cpu-0.1.13
# 可选：--amd-node 9c06c0cc55fb --arm-node f49b30cf994f
```

Key points:
- **Prerequisites**: Both architecture nodes deploy buildkit+image-builder (`deploy-buildkit-pair.sh --node <id>`), and version **≥0.2.15** (no longer writes `# syntax=docker/dockerfile:1`, so offline won't pull docker.io frontend);
- Intermediate tags: `<tag>-build-amd64` / `<tag>-build-arm64` (retained for traceability; final `<tag>` is an OCI index containing both platforms);
- Merging uses the registry HTTP API (`PUT /v2/.../manifests/<tag>`, no buildx/TLS needed);
- Measured (2026-10-17): amd64 leg 10s (cache hit), arm64 leg on jetson **native** 360s; final index platforms `['amd64','arm64']`, arm64 training task verified;
- Note: When deleting intermediate tags, **do not delete by digest** (they share manifests with the final index); to clean up, delete the final tag first, then the intermediate tags.

## 11. Componentized Paired Deployment (buildkit + image-builder)
- Role pair: `role=buildkit` (**controlled privileged**) + `role=image-builder` (unprivileged), on the same node, connected via **unix socket** (shared volume `<socket-dir>:/run/buildkit`).
- One-click: `MAAS_TOKEN=<jwt> bash deploy/scripts/deploy-buildkit-pair.sh --node <nodeId> [--registry ...]`.
- Controlled privilege: node-service allowlist — **only `buildkit` allows `privileged=true`** (others rejected and audited); `ComponentSpec.privileged` is passed through the protocol, and node-agent sets `Privileged`.
- Version lockstep: `defaultTag` for `buildkit` and `image-builder` must match (`check-buildkit-version.sh`, already in CI).
- `image-builder` can still build single-arch independently using the `docker-api` backend (no buildkitd required).

## Appendix: Build Layering and Cache Best Practices (2026-10-16)

**Problem**: Changing only trainer source code (wheel) still takes minutes and shows dependencies being "reinstalled/uninstalled".

**Diagnosis**: The framework dependency layer **is already cached**; the time comes from the final layer installing the wheel — trainer/sdk **runtime dependencies** (pydantic-settings, python-dotenv, etc.) are not front-loaded, so pip downloads/installs them during wheel installation; and `--no-cache-dir` leaves pip with no local cache.

**Conventions**:
1. **Front-load dependencies**: Wheel runtime dependencies must be written into the flavor's `build.frameworks` (`pydantic/pydantic-settings/python-dotenv/websockets/minio/structlog/prometheus-client`, etc.; single source of truth see `check-trainer-deps.sh`). Wheel installation should see "dependencies already satisfied" and no longer download.
2. **BuildKit cache mounts**: The renderer adds `--mount=type=cache,target=/root/.cache/pip|/var/cache/apt|/var/lib/apt/lists` to pip/apt, and removes `--no-cache-dir` (`dockerfile.py`).
3. **Layer order**: `FROM → ENV → apt → frameworks (依赖) → pip wheels (源码) → files/env/postBuild → healthcheck/entrypoint`, with source code as late as possible.
4. **Frontend syntax directive optional**: In offline environments, **do not** write `# syntax=docker/dockerfile:1` by default (it will fail pulling docker.io frontend); if an explicit frontend is needed, set `MAAS_DOCKERFILE_FRONTEND=<本地镜像 ref>`.
5. **Platform**: Local/dev builds explicitly use `--platform linux/amd64`; release builds are multi-arch (avoid qemu).
6. **Cache export**: Local iterations can disable `--export-cache` (enable in release pipelines).

**Measured**: First build after adding dependencies 594s (cold install); subsequently **changing only trainer source** builds in **21s** (42 steps CACHED, only downloading trainer wheel ~131KB).
**Jetson (spec59 inline Dockerfile)**: Applied in sync — added `python-dotenv`, pip `--mount=type=cache` cache mounts, trainer wheel aligned to `0.1.51`, released `cuda-jetson-0.2.19-arm64`.
